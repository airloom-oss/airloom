from __future__ import annotations

import asyncio
import json
import queue
import secrets
import sys
from collections import deque
from datetime import datetime

import numpy as np
import sounddevice as sd
from bleak import BleakClient, BleakScanner
from bleak.backends.device import BLEDevice
from PySide6.QtWidgets import (
    QApplication,
    QComboBox,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QMainWindow,
    QPlainTextEdit,
    QPushButton,
    QVBoxLayout,
    QWidget,
)
from qasync import QEventLoop, asyncSlot

from airloom_desktop.protocol import (
    PACKET_CHARACTERISTIC_UUID,
    SERVICE_UUID,
    AirloomPacket,
    ChunkReassembler,
    PacketType,
    chunk_envelope,
    decode_adpcm,
    decode_frame,
    derive_session_key,
    encode_adpcm,
    encode_control,
    encrypt_frame,
)

SAMPLE_RATE = 8_000
FRAME_SAMPLES = 160
SEEN_PACKET_LIMIT = 500


class MainWindow(QMainWindow):
    def __init__(self) -> None:
        super().__init__()
        self.setWindowTitle("Airloom")
        self.resize(720, 560)
        self.loop = asyncio.get_event_loop()
        self.devices: dict[str, BLEDevice] = {}
        self.clients: dict[str, BleakClient] = {}
        self.session_key: bytes | None = None
        self.local_node_id = secrets.randbits(32) or 1
        self.reassembler = ChunkReassembler()
        self.seen_ids: set[int] = set()
        self.seen_order: deque[int] = deque()
        self.playback_queue: queue.Queue[bytes] = queue.Queue(maxsize=24)
        self.voice_send_queue: asyncio.Queue[AirloomPacket] = asyncio.Queue(maxsize=4)
        self.voice_sender_task: asyncio.Task[None] | None = None
        self.write_locks: dict[str, asyncio.Lock] = {}
        self.output_stream: sd.OutputStream | None = None
        self.input_stream: sd.InputStream | None = None
        self.scanner: BleakScanner | None = None
        self.closing = False

        self.session_code = QLineEdit()
        self.session_code.setMaxLength(6)
        self.session_code.setPlaceholderText("6-character session code")
        self.device_list = QComboBox()
        self.scan_button = QPushButton("Find Airloom devices")
        self.connect_button = QPushButton("Connect")
        self.disconnect_button = QPushButton("Disconnect all")
        self.status = QLabel("Enter a session code, then find nearby Android hosts.")
        self.status.setWordWrap(True)
        self.ptt_button = QPushButton("Hold to talk")
        self.ptt_button.setEnabled(False)
        self.ptt_button.setMinimumHeight(52)
        self.chat_log = QPlainTextEdit()
        self.chat_log.setReadOnly(True)
        self.message_input = QLineEdit()
        self.message_input.setPlaceholderText("Write a message")
        self.send_button = QPushButton("Send")

        form = QGridLayout()
        form.addWidget(QLabel("Session code"), 0, 0)
        form.addWidget(self.session_code, 0, 1)
        form.addWidget(self.scan_button, 0, 2)
        form.addWidget(QLabel("Nearby Android host"), 1, 0)
        form.addWidget(self.device_list, 1, 1)
        form.addWidget(self.connect_button, 1, 2)

        controls = QHBoxLayout()
        controls.addWidget(self.ptt_button, 1)
        controls.addWidget(self.disconnect_button)

        chat_controls = QHBoxLayout()
        chat_controls.addWidget(self.message_input, 1)
        chat_controls.addWidget(self.send_button)

        layout = QVBoxLayout()
        layout.addLayout(form)
        layout.addWidget(self.status)
        layout.addLayout(controls)
        layout.addWidget(self.chat_log, 1)
        layout.addLayout(chat_controls)
        container = QWidget()
        container.setLayout(layout)
        self.setCentralWidget(container)

        self.scan_button.clicked.connect(self.scan_devices)
        self.connect_button.clicked.connect(self.connect_selected)
        self.disconnect_button.clicked.connect(self.disconnect_all)
        self.send_button.clicked.connect(self.send_chat)
        self.message_input.returnPressed.connect(self.send_button.click)
        self.ptt_button.pressed.connect(self.start_transmit)
        self.ptt_button.released.connect(self.stop_transmit)
        self.disconnect_button.setEnabled(False)

    @asyncSlot()
    async def scan_devices(self) -> None:
        self.scan_button.setEnabled(False)
        self.devices.clear()
        self.device_list.clear()
        self.status.setText("Scanning for Airloom BLE hosts...")
        try:
            self.scanner = BleakScanner(
                detection_callback=self._device_discovered,
                service_uuids=[SERVICE_UUID],
            )
            await self.scanner.start()
            await asyncio.sleep(8)
            await self.scanner.stop()
            if self.devices:
                self.status.setText(f"Found {len(self.devices)} Airloom host(s).")
            else:
                self.status.setText("No hosts found. Keep the Android session screen open and try again.")
        except Exception as error:
            self.status.setText(f"BLE scan failed: {error}")
        finally:
            self.scanner = None
            self.scan_button.setEnabled(True)

    def _device_discovered(self, device: BLEDevice, advertisement) -> None:
        if device.address in self.devices:
            return
        self.devices[device.address] = device
        name = device.name or getattr(advertisement, "local_name", None) or "Airloom host"
        self.device_list.addItem(f"{name} ({device.address})", device.address)

    @asyncSlot()
    async def connect_selected(self) -> None:
        address = self.device_list.currentData()
        if not address:
            self.status.setText("Scan and select an Android host first.")
            return
        if address in self.clients:
            self.status.setText("Already connected to this host.")
            return
        try:
            self.session_key = derive_session_key(self.session_code.text())
        except ValueError as error:
            self.status.setText(str(error))
            return

        self.connect_button.setEnabled(False)
        client: BleakClient | None = None
        try:
            device = self.devices[address]
            client = BleakClient(
                device,
                disconnected_callback=lambda _client: self.loop.call_soon_threadsafe(
                    self._handle_disconnect, address
                ),
            )
            await client.connect()
            services = client.services
            service = services.get_service(SERVICE_UUID)
            if service is None or service.get_characteristic(PACKET_CHARACTERISTIC_UUID) is None:
                await client.disconnect()
                raise RuntimeError("The device does not expose the Airloom packet service.")
            await client.start_notify(
                PACKET_CHARACTERISTIC_UUID,
                lambda _sender, data: self._notification_received(address, bytes(data)),
            )
            self.clients[address] = client
            self._ensure_audio_output()
            self.ptt_button.setEnabled(True)
            self.disconnect_button.setEnabled(True)
            self.status.setText(f"Connected to {device.name or address}.")
            self._log("Connected to an Airloom host.")
        except Exception as error:
            if client is not None and client.is_connected and address not in self.clients:
                try:
                    await client.disconnect()
                except Exception as cleanup_error:
                    self._log(f"Could not close failed BLE connection: {cleanup_error}")
            self.status.setText(f"Connection failed: {error}")
        finally:
            self.connect_button.setEnabled(True)

    def _ensure_audio_output(self) -> None:
        if self.output_stream is not None:
            return
        try:
            self.output_stream = sd.OutputStream(
                samplerate=SAMPLE_RATE,
                channels=1,
                dtype="int16",
                blocksize=FRAME_SAMPLES,
                callback=self._playback_callback,
            )
            self.output_stream.start()
        except Exception as error:
            self.output_stream = None
            self._log(f"Audio output unavailable: {error}")

    def _playback_callback(self, output, frames, _time_info, _status) -> None:
        output.fill(0)
        if frames != FRAME_SAMPLES:
            return
        try:
            frame = self.playback_queue.get_nowait()
        except queue.Empty:
            return
        output[:] = np.frombuffer(frame, dtype=np.int16).reshape((FRAME_SAMPLES, 1))

    def _notification_received(self, peer_id: str, data: bytes) -> None:
        if data and data[0] == 0x03:
            data = self.reassembler.accept(peer_id, data) or b""
            if not data:
                return
        key = self.session_key
        if key is None:
            return
        try:
            frame_type, plaintext = decode_frame(data, key)
        except Exception:
            return
        if frame_type == 1:
            try:
                packet = AirloomPacket.decode(plaintext)
            except ValueError:
                return
            if packet.sender_id == self.local_node_id or packet.packet_id in self.seen_ids:
                return
            self._remember_packet(packet.packet_id)
            if packet.packet_type == PacketType.VOICE:
                pcm = decode_adpcm(packet.payload)
                if pcm:
                    self._queue_audio(pcm)
            elif packet.packet_type != PacketType.VOICE:
                self._log(f"Received Airloom packet type {packet.packet_type.name.lower()}.")
            if packet.ttl > 1:
                self._spawn_packet_send(packet.with_ttl(packet.ttl - 1), exclude=peer_id)
        elif frame_type == 2:
            self._display_control(plaintext)

    def _remember_packet(self, packet_id: int) -> None:
        self.seen_ids.add(packet_id)
        self.seen_order.append(packet_id)
        if len(self.seen_order) > SEEN_PACKET_LIMIT:
            self.seen_ids.discard(self.seen_order.popleft())

    def _queue_audio(self, pcm: bytes) -> None:
        if len(pcm) != FRAME_SAMPLES * 2:
            return
        try:
            self.playback_queue.put_nowait(pcm)
        except queue.Full:
            try:
                self.playback_queue.get_nowait()
                self.playback_queue.put_nowait(pcm)
            except queue.Empty:
                pass

    @asyncSlot()
    async def send_chat(self) -> None:
        text = self.message_input.text().strip()
        if not text:
            return
        control = {
            "type": "chat",
            "sender": "Desktop",
            "text": text[:2_000],
            "timestamp": datetime.now().strftime("%I:%M %p").lstrip("0"),
        }
        try:
            await self._send_control(control)
            self._log(f"You: {text[:2_000]}")
            self.message_input.clear()
        except Exception as error:
            self.status.setText(f"Message send failed: {error}")

    def _display_control(self, payload: bytes) -> None:
        try:
            message = json.loads(payload.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            return
        if not isinstance(message, dict):
            return
        message_type = message.get("type")
        sender = str(message.get("sender", "Nearby member"))[:40]
        if message_type == "chat":
            text = str(message.get("text", ""))[:2_000]
            if text:
                self._log(f"{sender}: {text}")
        elif message_type == "attachment":
            label = str(message.get("label", ""))[:120]
            if label:
                self._log(f"{sender} shared {label}.")

    def _log(self, message: str) -> None:
        self.chat_log.appendPlainText(message.replace("\x00", ""))

    async def _send_control(self, payload: dict[str, object]) -> None:
        key = self.session_key
        if key is None or not self.clients:
            raise RuntimeError("Connect to an Airloom host before sending.")
        envelope = encrypt_frame(2, encode_control(payload), key)
        await self._send_envelope(envelope)

    async def _send_packet(self, packet: AirloomPacket, exclude: str | None = None) -> None:
        key = self.session_key
        if key is None:
            return
        envelope = encrypt_frame(1, packet.encode(), key)
        await self._send_envelope(envelope, exclude=exclude)

    def _spawn_packet_send(self, packet: AirloomPacket, exclude: str | None = None) -> None:
        task = asyncio.create_task(self._send_packet(packet, exclude))

        def report_error(completed: asyncio.Task[None]) -> None:
            try:
                completed.result()
            except Exception as error:
                self.status.setText(f"BLE packet send failed: {error}")

        task.add_done_callback(report_error)

    async def _send_envelope(self, envelope: bytes, exclude: str | None = None) -> None:
        for address, client in tuple(self.clients.items()):
            if address == exclude or not client.is_connected:
                continue
            payload_size = max(20, int(getattr(client, "mtu_size", 23)) - 3)
            lock = self.write_locks.setdefault(address, asyncio.Lock())
            async with lock:
                for chunk in chunk_envelope(envelope, payload_size):
                    await client.write_gatt_char(PACKET_CHARACTERISTIC_UUID, chunk, response=False)
                    if len(chunk) >= 20:
                        await asyncio.sleep(0.005)

    def _schedule_voice_send(self, pcm: bytes) -> None:
        if not self.clients:
            return
        try:
            adpcm = encode_adpcm(pcm)
            packet = AirloomPacket(
                packet_id=secrets.randbits(64) or 1,
                sender_id=self.local_node_id,
                ttl=3,
                packet_type=PacketType.VOICE,
                payload=adpcm,
            )
            self._remember_packet(packet.packet_id)
            if self.voice_send_queue.full():
                self.voice_send_queue.get_nowait()
                self.voice_send_queue.task_done()
            self.voice_send_queue.put_nowait(packet)
            if self.voice_sender_task is None or self.voice_sender_task.done():
                self.voice_sender_task = asyncio.create_task(self._drain_voice_queue())
        except Exception as error:
            self.status.setText(f"Audio send failed: {error}")

    async def _drain_voice_queue(self) -> None:
        while self.clients:
            try:
                packet = self.voice_send_queue.get_nowait()
            except asyncio.QueueEmpty:
                return
            try:
                await self._send_packet(packet)
            except Exception as error:
                self.status.setText(f"Audio send failed: {error}")
            finally:
                self.voice_send_queue.task_done()

    def start_transmit(self) -> None:
        if self.input_stream is not None or not self.clients:
            return
        try:
            self.input_stream = sd.InputStream(
                samplerate=SAMPLE_RATE,
                channels=1,
                dtype="int16",
                blocksize=FRAME_SAMPLES,
                callback=self._capture_callback,
            )
            self.input_stream.start()
            self.ptt_button.setText("Transmitting...")
        except Exception as error:
            self.input_stream = None
            self.status.setText(f"Microphone unavailable: {error}")

    def _capture_callback(self, input_data, _frames, _time_info, status) -> None:
        if status:
            try:
                self.loop.call_soon_threadsafe(self.status.setText, f"Audio input status: {status}")
            except RuntimeError:
                return
        pcm = bytes(input_data)
        if len(pcm) == FRAME_SAMPLES * 2:
            try:
                self.loop.call_soon_threadsafe(self._schedule_voice_send, pcm)
            except RuntimeError:
                return

    def stop_transmit(self) -> None:
        stream = self.input_stream
        self.input_stream = None
        if stream is not None:
            try:
                stream.stop()
                stream.close()
            except Exception as error:
                self._log(f"Could not stop microphone cleanly: {error}")
        self.ptt_button.setText("Hold to talk")

    def _close_audio_output(self) -> None:
        stream = self.output_stream
        self.output_stream = None
        if stream is None:
            return
        try:
            stream.stop()
            stream.close()
        except Exception as error:
            self._log(f"Could not stop speaker output cleanly: {error}")

    def _handle_disconnect(self, address: str) -> None:
        self.clients.pop(address, None)
        self.write_locks.pop(address, None)
        if not self.clients:
            self._clear_voice_queue()
            self.stop_transmit()
            self.ptt_button.setEnabled(False)
            self.disconnect_button.setEnabled(False)
            self._close_audio_output()
        self.status.setText(f"Disconnected from {address}.")

    @asyncSlot()
    async def disconnect_all(self) -> None:
        await self._disconnect_all()

    async def _disconnect_all(self) -> None:
        self._clear_voice_queue()
        self.stop_transmit()
        clients = list(self.clients.items())
        self.clients.clear()
        for _address, client in clients:
            try:
                await client.disconnect()
            except Exception as error:
                self._log(f"BLE disconnect failed: {error}")
        self.write_locks.clear()
        self._close_audio_output()
        self.ptt_button.setEnabled(False)
        self.disconnect_button.setEnabled(False)
        self.status.setText("Disconnected.")

    def _clear_voice_queue(self) -> None:
        while True:
            try:
                self.voice_send_queue.get_nowait()
                self.voice_send_queue.task_done()
            except asyncio.QueueEmpty:
                return

    def closeEvent(self, event) -> None:
        if self.closing:
            event.accept()
            return
        event.ignore()
        self.closing = True
        asyncio.create_task(self._close_async())

    async def _close_async(self) -> None:
        if self.scanner is not None:
            try:
                await self.scanner.stop()
            except Exception as error:
                self._log(f"BLE scan shutdown failed: {error}")
        await self._disconnect_all()
        QApplication.instance().quit()


def main() -> None:
    app = QApplication(sys.argv)
    app.setApplicationName("Airloom")
    app.setQuitOnLastWindowClosed(False)
    loop = QEventLoop(app)
    asyncio.set_event_loop(loop)
    window = MainWindow()
    window.show()
    with loop:
        loop.run_forever()


if __name__ == "__main__":
    main()
