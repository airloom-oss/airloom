"""Wire-compatible Airloom packet, ADPCM, and BLE encryption helpers."""

from __future__ import annotations

import hashlib
import hmac
import json
import math
import secrets
import struct
import time
from dataclasses import dataclass
from enum import IntEnum

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

SERVICE_UUID = "a1b2c3d4-e5f6-47a8-9b0c-1d2e3f4a5b6c"
PACKET_CHARACTERISTIC_UUID = "a1b2c3d4-e5f6-47a8-9b0c-1d2e3f4a5b6d"
SESSION_CHARACTERISTIC_UUID = "a1b2c3d4-e5f6-47a8-9b0c-1d2e3f4a5b6e"

FRAME_MESH_PACKET = 0x01
FRAME_CONTROL_JSON = 0x02
FRAME_CHUNK = 0x03
CHUNK_HEADER_BYTES = 5
MAX_ENVELOPE_BYTES = 39_000
ADPCM_HEADER_BYTES = 4
ADPCM_FLAG = 0x80
LEGACY_ADPCM_MARKER = 0x41

_INDEX_TABLE = (-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)
_STEP_TABLE = (
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17,
    19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
    50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
    130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
    337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
    876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
    2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358,
    5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
    15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
)


class PacketType(IntEnum):
    VOICE = 1
    PING = 2
    LOCATION = 3


@dataclass(frozen=True)
class AirloomPacket:
    packet_id: int
    sender_id: int
    ttl: int
    packet_type: PacketType
    payload: bytes

    def encode(self) -> bytes:
        if not 0 <= self.packet_id <= 0xFFFFFFFFFFFFFFFF:
            raise ValueError("packet id must fit in uint64")
        if not 0 <= self.sender_id <= 0xFFFFFFFF:
            raise ValueError("sender id must fit in uint32")
        if not 0 <= self.ttl <= 0xFF:
            raise ValueError("ttl must fit in uint8")
        return struct.pack(">QIBB", self.packet_id, self.sender_id, self.ttl, self.packet_type) + self.payload

    @classmethod
    def decode(cls, frame: bytes) -> AirloomPacket:
        if len(frame) < 14:
            raise ValueError("Airloom packet must contain its 14-byte header")
        packet_id, sender_id, ttl, packet_type = struct.unpack_from(">QIBB", frame)
        try:
            kind = PacketType(packet_type)
        except ValueError as error:
            raise ValueError("unsupported Airloom packet type") from error
        return cls(packet_id, sender_id, ttl, kind, frame[14:])

    def with_ttl(self, ttl: int) -> AirloomPacket:
        return AirloomPacket(self.packet_id, self.sender_id, ttl, self.packet_type, self.payload)


@dataclass
class _ChunkBuffer:
    created_at: float
    total: int
    chunks: list[bytes | None]


def derive_session_key(session_code: str) -> bytes:
    code = session_code.strip().upper()
    if len(code) != 6 or not code.isascii() or not code.isalnum():
        raise ValueError("session code must contain exactly six ASCII letters or digits")
    ikm = code.encode("ascii")
    salt = b"airloom-ble-mesh-v1"
    info = b"airloom-session-aead-key"
    pseudorandom_key = hmac.new(salt, ikm, hashlib.sha256).digest()
    return hmac.new(pseudorandom_key, info + b"\x01", hashlib.sha256).digest()


def encrypt_frame(frame_type: int, plaintext: bytes, key: bytes) -> bytes:
    if frame_type not in (FRAME_MESH_PACKET, FRAME_CONTROL_JSON):
        raise ValueError("unsupported Airloom frame type")
    if len(key) != 32:
        raise ValueError("Airloom AES-GCM keys must be 32 bytes")
    nonce = secrets.token_bytes(12)
    return bytes((frame_type,)) + nonce + AESGCM(key).encrypt(nonce, plaintext, bytes((frame_type,)))


def decode_frame(envelope: bytes, key: bytes) -> tuple[int, bytes]:
    if len(key) != 32 or len(envelope) < 1 + 12 + 16:
        raise ValueError("invalid or truncated encrypted Airloom frame")
    frame_type = envelope[0]
    if frame_type not in (FRAME_MESH_PACKET, FRAME_CONTROL_JSON):
        raise ValueError("unsupported Airloom frame type")
    nonce = envelope[1:13]
    plaintext = AESGCM(key).decrypt(nonce, envelope[13:], bytes((frame_type,)))
    return frame_type, plaintext


def decrypt_frame(envelope: bytes, key: bytes) -> tuple[int, bytes]:
    return decode_frame(envelope, key)


def encode_adpcm(pcm: bytes) -> bytes:
    if len(pcm) % 2:
        raise ValueError("PCM data must contain whole 16-bit samples")
    sample_count = len(pcm) // 2
    if sample_count == 0:
        return b""
    if sample_count > 255:
        raise ValueError("ADPCM frames support at most 255 samples")

    samples = struct.unpack(f"<{sample_count}h", pcm)
    predictor = samples[0]
    step_index = 0
    out = bytearray(struct.pack("<hBB", predictor, step_index | ADPCM_FLAG, sample_count))
    pending_nibble: int | None = None

    for sample in samples[1:]:
        step = _STEP_TABLE[step_index]
        diff = sample - predictor
        nibble = 0
        if diff < 0:
            nibble = 8
            diff = -diff
        vpdiff = step >> 3
        if diff >= step:
            nibble |= 4
            diff -= step
            vpdiff += step
        if diff >= (step >> 1):
            nibble |= 2
            diff -= step >> 1
            vpdiff += step >> 1
        if diff >= (step >> 2):
            nibble |= 1
            vpdiff += step >> 2

        predictor += -vpdiff if nibble & 8 else vpdiff
        predictor = max(-32768, min(32767, predictor))
        step_index = max(0, min(len(_STEP_TABLE) - 1, step_index + _INDEX_TABLE[nibble]))

        if pending_nibble is None:
            pending_nibble = nibble
        else:
            out.append((nibble << 4) | pending_nibble)
            pending_nibble = None
    if pending_nibble is not None:
        out.append(pending_nibble)
    return bytes(out)


def decode_adpcm(frame: bytes) -> bytes:
    if len(frame) < ADPCM_HEADER_BYTES:
        return frame

    predictor, index_byte, sample_count_byte = struct.unpack_from("<hBB", frame)
    has_current_header = bool(index_byte & ADPCM_FLAG)
    step_index = index_byte & 0x7F if has_current_header else index_byte
    if step_index >= len(_STEP_TABLE):
        return frame
    if has_current_header:
        sample_count = sample_count_byte
        if sample_count == 0 or len(frame) != ADPCM_HEADER_BYTES + sample_count // 2:
            return frame
    elif sample_count_byte == LEGACY_ADPCM_MARKER and len(frame) == 84:
        sample_count = 160
    else:
        return frame

    output = bytearray(sample_count * 2)
    struct.pack_into("<h", output, 0, predictor)
    sample_offset = 1
    for packed in frame[ADPCM_HEADER_BYTES:]:
        for nibble in (packed & 0x0F, packed >> 4):
            if sample_offset >= sample_count:
                break
            step = _STEP_TABLE[step_index]
            vpdiff = step >> 3
            if nibble & 4:
                vpdiff += step
            if nibble & 2:
                vpdiff += step >> 1
            if nibble & 1:
                vpdiff += step >> 2
            predictor += -vpdiff if nibble & 8 else vpdiff
            predictor = max(-32768, min(32767, predictor))
            step_index = max(0, min(len(_STEP_TABLE) - 1, step_index + _INDEX_TABLE[nibble]))
            struct.pack_into("<h", output, sample_offset * 2, predictor)
            sample_offset += 1
    return bytes(output)


class ChunkReassembler:
    """Bounds partial BLE messages and expires incomplete data."""

    def __init__(self, timeout_seconds: float = 4.0, max_buffers: int = 64) -> None:
        self._timeout_seconds = timeout_seconds
        self._max_buffers = max_buffers
        self._buffers: dict[tuple[str, int], _ChunkBuffer] = {}

    def accept(self, peer_id: str, chunk: bytes, now: float | None = None) -> bytes | None:
        current_time = time.monotonic() if now is None else now
        self._buffers = {
            key: value for key, value in self._buffers.items()
            if current_time - value.created_at <= self._timeout_seconds
        }
        if len(chunk) < CHUNK_HEADER_BYTES or chunk[0] != FRAME_CHUNK or not chunk[5:]:
            return None
        _, message_id, index, total = struct.unpack_from(">B H B B", chunk)
        if total == 0 or index >= total:
            return None
        key = (peer_id, message_id)
        entry = self._buffers.get(key)
        if entry is None:
            if len(self._buffers) >= self._max_buffers:
                return None
            entry = _ChunkBuffer(current_time, total, [None] * total)
            self._buffers[key] = entry
        if entry.total != total:
            self._buffers.pop(key, None)
            return None
        if entry.chunks[index] is None:
            entry.chunks[index] = chunk[CHUNK_HEADER_BYTES:]
        if any(part is None for part in entry.chunks):
            return None
        message = b"".join(part for part in entry.chunks if part is not None)
        self._buffers.pop(key, None)
        if len(message) > MAX_ENVELOPE_BYTES:
            return None
        return message


def chunk_envelope(envelope: bytes, att_payload_bytes: int, message_id: int | None = None) -> list[bytes]:
    if len(envelope) > MAX_ENVELOPE_BYTES:
        raise ValueError("BLE message exceeds the supported size")
    if att_payload_bytes <= CHUNK_HEADER_BYTES:
        raise ValueError("Bluetooth ATT payload is too small")
    if len(envelope) <= att_payload_bytes:
        return [envelope]
    chunk_body_size = att_payload_bytes - CHUNK_HEADER_BYTES
    chunk_count = math.ceil(len(envelope) / chunk_body_size)
    if chunk_count > 255:
        raise ValueError("BLE message requires too many chunks")
    if message_id is None:
        message_id = secrets.randbelow(0x10000)
    if not 0 <= message_id <= 0xFFFF:
        raise ValueError("chunk message id must fit in uint16")
    chunks = []
    for index in range(chunk_count):
        payload = envelope[index * chunk_body_size : (index + 1) * chunk_body_size]
        chunks.append(struct.pack(">B H B B", FRAME_CHUNK, message_id, index, chunk_count) + payload)
    return chunks


def encode_control(payload: dict[str, object]) -> bytes:
    return json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
