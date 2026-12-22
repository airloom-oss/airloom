package com.airloom.wrapper

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Cross-platform Bluetooth LE GATT Central + Peripheral transport for Airloom.
 *
 * Uses identical UUIDs and framing across Windows (WinRT), macOS (CoreBluetooth),
 * Linux (BlueZ), iOS (CoreBluetooth), and Android:
 *
 * Wire envelope (before MTU chunking):
 *   byte 0     : frame type
 *                - 0x01 = Encrypted AirloomCore packet (voice / ping / location)
 *                - 0x02 = Encrypted session JSON envelope (chat / presence)
 *   byte 1..N  : payload (AES-256-GCM sealed when session key is active)
 *
 * Chunk header (when envelope exceeds peer ATT payload size):
 *   byte 0     : 0x03 (chunk frame marker)
 *   byte 1..2  : uint16 big-endian message ID
 *   byte 3     : uint8 chunk index (0..total-1)
 *   byte 4     : uint8 total chunks
 *   byte 5..N  : chunk slice
 */
class AirloomTransport(
    private val context: Context,
    private val onMeshPacketReceived: (packetBytes: ByteArray, fromPeerID: String) -> Unit,
    private val onControlJsonReceived: (json: String, fromPeerID: String) -> Unit,
    private val onPeerCountChanged: (Int) -> Unit = {},
    private val onTransportError: (String) -> Unit = {},
) {
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-47A8-9B0C-1D2E3F4A5B6C")
        val PACKET_CHAR_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-47A8-9B0C-1D2E3F4A5B6D")
        val SESSION_CHAR_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-47A8-9B0C-1D2E3F4A5B6E")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val FRAME_MESH_PACKET: Byte = 0x01
        const val FRAME_CONTROL_JSON: Byte = 0x02
        const val FRAME_CHUNK: Byte = 0x03

        private const val CHUNK_HEADER_BYTES = 5
        private const val DEFAULT_CHUNK_PAYLOAD = 160
        private const val REASSEMBLY_TTL_MS = 4_000L
        private const val MAX_REASSEMBLY_BUFFERS = 64
    }

    private data class ReassemblyKey(val peerId: String, val messageId: Int)
    private data class ReassemblyBuffer(
        val totalChunks: Int,
        val createdAtMs: Long,
        val chunks: Array<ByteArray?>,
        var receivedCount: Int = 0,
    )

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val running = AtomicBoolean(false)
    private val nextMessageId = AtomicInteger(1)

    @Volatile
    private var sessionKey: ByteArray? = null

    @Volatile
    private var sessionCode: String = ""

    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var packetCharacteristic: BluetoothGattCharacteristic? = null
    private var sessionCharacteristic: BluetoothGattCharacteristic? = null

    private val connectedGatts = ConcurrentHashMap<String, BluetoothGatt>()
    private val centralSubscribers = ConcurrentHashMap<String, BluetoothDevice>()
    private val reassemblyMap = ConcurrentHashMap<ReassemblyKey, ReassemblyBuffer>()

    val isRunning: Boolean get() = running.get()

    val connectedPeerCount: Int
        get() = (connectedGatts.keys + centralSubscribers.keys).size

    /** Configures per-session AES-256-GCM encryption from the shared 6-character code. */
    fun setSession(code: String?) {
        if (code.isNullOrBlank()) {
            sessionCode = ""
            sessionKey = null
        } else {
            val clean = code.trim().uppercase()
            sessionCode = clean
            sessionKey = AirloomCrypto.deriveSessionKey(clean)
        }
        sessionCharacteristic?.value = sessionCode.toByteArray(Charsets.UTF_8)
    }

    /** Starts BLE advertising, GATT server, and scanning. Safe to call repeatedly. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            onTransportError("Bluetooth is turned off or unavailable on this device.")
            return false
        }
        if (!running.compareAndSet(false, true)) return true

        val serverStarted = startGattServer()
        val advStarted = startAdvertising()
        val scanStarted = startScanning()

        if (!serverStarted && !advStarted && !scanStarted) {
            running.set(false)
            return false
        }
        return true
    }

    /** Stops scanning, advertising, and closes all active GATT connections. */
    @SuppressLint("MissingPermission")
    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { scanner?.stopScan(scanCallback) }
        runCatching { advertiser?.stopAdvertising(advertiseCallback) }
        connectedGatts.values.forEach { gatt ->
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
        connectedGatts.clear()
        centralSubscribers.clear()
        reassemblyMap.clear()
        runCatching { gattServer?.close() }
        gattServer = null
        scanner = null
        advertiser = null
        onPeerCountChanged(0)
    }

    /** Encrypts and broadcasts an `AirloomCore` packet to connected BLE peers. */
    fun sendMeshPacket(packetBytes: ByteArray, excludingPeerID: String? = null) {
        val key = sessionKey ?: return
        val sealed = AirloomCrypto.encrypt(packetBytes, key, aad = byteArrayOf(FRAME_MESH_PACKET))
        val envelope = wrapFrame(FRAME_MESH_PACKET, sealed)
        broadcastEnvelope(envelope, excludingPeerID)
    }

    /** Encrypts and broadcasts a UTF-8 JSON session/chat envelope to connected BLE peers. */
    fun sendControlJson(json: String, excludingPeerID: String? = null) {
        val key = sessionKey ?: return
        val sealed = AirloomCrypto.encrypt(json.toByteArray(Charsets.UTF_8), key, aad = byteArrayOf(FRAME_CONTROL_JSON))
        val envelope = wrapFrame(FRAME_CONTROL_JSON, sealed)
        broadcastEnvelope(envelope, excludingPeerID)
    }

    private fun wrapFrame(type: Byte, body: ByteArray): ByteArray {
        val out = ByteArray(1 + body.size)
        out[0] = type
        System.arraycopy(body, 0, out, 1, body.size)
        return out
    }

    private fun chunkEnvelope(envelope: ByteArray): List<ByteArray> {
        if (envelope.size <= DEFAULT_CHUNK_PAYLOAD) {
            return listOf(envelope)
        }
        val maxBody = DEFAULT_CHUNK_PAYLOAD - CHUNK_HEADER_BYTES
        val total = ((envelope.size + maxBody - 1) / maxBody).coerceAtMost(255)
        val msgId = nextMessageId.getAndIncrement() and 0xFFFF
        val chunks = ArrayList<ByteArray>(total)
        for (idx in 0 until total) {
            val start = idx * maxBody
            val end = minOf(start + maxBody, envelope.size)
            val sliceLen = end - start
            val packet = ByteBuffer.allocate(CHUNK_HEADER_BYTES + sliceLen)
                .put(FRAME_CHUNK)
                .putShort(msgId.toShort())
                .put(idx.toByte())
                .put(total.toByte())
                .put(envelope, start, sliceLen)
                .array()
            chunks.add(packet)
        }
        return chunks
    }

    @SuppressLint("MissingPermission")
    private fun broadcastEnvelope(envelope: ByteArray, excludingPeerID: String?) {
        if (!running.get()) return
        val chunks = chunkEnvelope(envelope)
        for (chunk in chunks) {
            // Send to peripherals we connected to as a Central
            connectedGatts.forEach { (peerId, gatt) ->
                if (peerId != excludingPeerID) {
                    val ch = gatt.getService(SERVICE_UUID)?.getCharacteristic(PACKET_CHAR_UUID) ?: return@forEach
                    writeCharacteristicCompat(gatt, ch, chunk)
                }
            }
            // Notify centrals subscribed to our GATT Server
            val server = gattServer
            val notifyChar = packetCharacteristic
            if (server != null && notifyChar != null) {
                centralSubscribers.forEach { (peerId, device) ->
                    if (peerId != excludingPeerID) {
                        notifyCharacteristicCompat(server, device, notifyChar, chunk)
                    }
                }
            }
        }
    }

    private fun handleIncomingFrame(bytes: ByteArray, peerId: String) {
        if (bytes.isEmpty()) return
        if (bytes[0] == FRAME_CHUNK) {
            val assembled = reassembleChunk(bytes, peerId) ?: return
            dispatchEnvelope(assembled, peerId)
        } else {
            dispatchEnvelope(bytes, peerId)
        }
    }

    private fun reassembleChunk(chunk: ByteArray, peerId: String): ByteArray? {
        if (chunk.size < CHUNK_HEADER_BYTES) return null
        val now = System.currentTimeMillis()
        // Evict stale partial buffers
        reassemblyMap.entries.removeIf { now - it.value.createdAtMs > REASSEMBLY_TTL_MS }
        if (reassemblyMap.size > MAX_REASSEMBLY_BUFFERS) {
            reassemblyMap.clear()
        }

        val buf = ByteBuffer.wrap(chunk)
        buf.get() // FRAME_CHUNK
        val msgId = buf.short.toInt() and 0xFFFF
        val index = buf.get().toInt() and 0xFF
        val total = buf.get().toInt() and 0xFF
        if (total == 0 || index >= total) return null

        val data = ByteArray(buf.remaining())
        buf.get(data)

        val key = ReassemblyKey(peerId, msgId)
        val entry = reassemblyMap.getOrPut(key) {
            ReassemblyBuffer(totalChunks = total, createdAtMs = now, chunks = arrayOfNulls(total))
        }
        if (entry.chunks[index] == null) {
            entry.chunks[index] = data
            entry.receivedCount++
        }
        if (entry.receivedCount < entry.totalChunks) return null
        reassemblyMap.remove(key)

        val totalSize = entry.chunks.sumOf { it?.size ?: 0 }
        val result = ByteArray(totalSize)
        var offset = 0
        for (part in entry.chunks) {
            if (part == null) return null
            System.arraycopy(part, 0, result, offset, part.size)
            offset += part.size
        }
        return result
    }

    private fun dispatchEnvelope(envelope: ByteArray, peerId: String) {
        if (envelope.size < 2) return
        val key = sessionKey ?: return
        val frameType = envelope[0]
        val sealedBody = envelope.copyOfRange(1, envelope.size)
        val plaintext = AirloomCrypto.decrypt(sealedBody, key, aad = byteArrayOf(frameType)) ?: return

        when (frameType) {
            FRAME_MESH_PACKET -> onMeshPacketReceived(plaintext, peerId)
            FRAME_CONTROL_JSON -> onControlJsonReceived(plaintext.toString(Charsets.UTF_8), peerId)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGattServer(): Boolean = runCatching {
        val manager = bluetoothManager ?: return false
        val server = manager.openGattServer(context, gattServerCallback) ?: return false
        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        val packetChar = BluetoothGattCharacteristic(
            PACKET_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        packetChar.addDescriptor(
            BluetoothGattDescriptor(
                CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )

        val sessionChar = BluetoothGattCharacteristic(
            SESSION_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        sessionChar.value = sessionCode.toByteArray(Charsets.UTF_8)

        service.addCharacteristic(packetChar)
        service.addCharacteristic(sessionChar)
        server.addService(service)

        gattServer = server
        packetCharacteristic = packetChar
        sessionCharacteristic = sessionChar
        true
    }.getOrElse { err ->
        onTransportError("BLE GATT server failed: ${err.message ?: err.javaClass.simpleName}")
        false
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertising(): Boolean = runCatching {
        val adv = adapter?.bluetoothLeAdvertiser ?: return false
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()
        adv.startAdvertising(settings, data, advertiseCallback)
        advertiser = adv
        true
    }.getOrElse { err ->
        onTransportError("BLE advertising unavailable: ${err.message ?: err.javaClass.simpleName}")
        false
    }

    @SuppressLint("MissingPermission")
    private fun startScanning(): Boolean = runCatching {
        val leScanner = adapter?.bluetoothLeScanner ?: return false
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        leScanner.startScan(listOf(filter), settings, scanCallback)
        scanner = leScanner
        true
    }.getOrElse { err ->
        onTransportError("BLE scan failed: ${err.message ?: err.javaClass.simpleName}")
        false
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            onTransportError("BLE advertise failed (code $errorCode)")
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val addr = device.address ?: return
            if (connectedGatts.containsKey(addr)) return
            runCatching {
                device.connectGatt(context, false, gattClientCallback, BluetoothDevice.TRANSPORT_LE)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            onTransportError("BLE scan error (code $errorCode)")
        }
    }

    private val gattClientCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val addr = gatt.device?.address ?: return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedGatts[addr] = gatt
                onPeerCountChanged(connectedPeerCount)
                gatt.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectedGatts.remove(addr)
                runCatching { gatt.close() }
                onPeerCountChanged(connectedPeerCount)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            gatt.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val service = gatt.getService(SERVICE_UUID) ?: return
            val packetChar = service.getCharacteristic(PACKET_CHAR_UUID) ?: return
            gatt.setCharacteristicNotification(packetChar, true)
            val cccd = packetChar.getDescriptor(CCCD_UUID) ?: return
            writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic.uuid == PACKET_CHAR_UUID) {
                val value = characteristic.value ?: return
                val peerId = gatt.device?.address ?: "ble-peer"
                handleIncomingFrame(value, peerId)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == PACKET_CHAR_UUID) {
                val peerId = gatt.device?.address ?: "ble-peer"
                handleIncomingFrame(value, peerId)
            }
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val addr = device.address ?: return
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                centralSubscribers.remove(addr)
                onPeerCountChanged(connectedPeerCount)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid == SESSION_CHAR_UUID) {
                val full = sessionCode.toByteArray(Charsets.UTF_8)
                val slice = if (offset < full.size) full.copyOfRange(offset, full.size) else ByteArray(0)
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            } else {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            if (characteristic.uuid == PACKET_CHAR_UUID && value != null) {
                val peerId = device.address ?: "ble-central"
                handleIncomingFrame(value, peerId)
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val addr = device.address ?: ""
            if (descriptor.uuid == CCCD_UUID && value != null) {
                if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                    centralSubscribers[addr] = device
                } else {
                    centralSubscribers.remove(addr)
                }
                onPeerCountChanged(connectedPeerCount)
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, value, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = value
            gatt.writeCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun notifyCharacteristicCompat(
        server: BluetoothGattServer,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            server.notifyCharacteristicChanged(device, characteristic, false, value)
        } else {
            characteristic.value = value
            server.notifyCharacteristicChanged(device, characteristic, false)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, value)
        } else {
            descriptor.value = value
            gatt.writeDescriptor(descriptor)
        }
    }
}
