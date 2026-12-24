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
import android.bluetooth.BluetoothStatusCodes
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
import java.util.ArrayDeque
import java.util.UUID
import java.util.Locale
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
        val SERVICE_UUID: UUID = AirloomBleSpec.SERVICE_UUID
        val PACKET_CHAR_UUID: UUID = AirloomBleSpec.PACKET_CHARACTERISTIC_UUID
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val FRAME_MESH_PACKET: Byte = 0x01
        const val FRAME_CONTROL_JSON: Byte = 0x02
        const val FRAME_CHUNK: Byte = 0x03

        private const val CHUNK_HEADER_BYTES = 5
        private const val DEFAULT_ATT_PAYLOAD_BYTES = 20
        private const val MAX_ENVELOPE_BYTES = 39_000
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

    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var packetCharacteristic: BluetoothGattCharacteristic? = null

    private val connectedGatts = ConcurrentHashMap<String, BluetoothGatt>()
    private val connectingPeerIDs = ConcurrentHashMap.newKeySet<String>()
    private val centralSubscribers = ConcurrentHashMap<String, BluetoothDevice>()
    private val clientAttPayloadBytes = ConcurrentHashMap<String, Int>()
    private val serverAttPayloadBytes = ConcurrentHashMap<String, Int>()
    private val clientWriteQueues = ConcurrentHashMap<String, ArrayDeque<ByteArray>>()
    private val serverNotifyQueues = ConcurrentHashMap<String, ArrayDeque<ByteArray>>()
    private val clientWritesInFlight = ConcurrentHashMap.newKeySet<String>()
    private val serverNotificationsInFlight = ConcurrentHashMap.newKeySet<String>()
    private val clientWriteLock = Any()
    private val serverNotifyLock = Any()
    private val reassemblyMap = ConcurrentHashMap<ReassemblyKey, ReassemblyBuffer>()

    val isRunning: Boolean get() = running.get()

    val connectedPeerCount: Int
        get() = (connectedGatts.keys + centralSubscribers.keys).toSet().size

    /** Configures per-session AES-256-GCM encryption from the shared 6-character code. */
    fun setSession(code: String?) {
        if (code.isNullOrBlank()) {
            sessionKey = null
        } else {
            val clean = code.trim().uppercase(Locale.US)
            sessionKey = AirloomCrypto.deriveSessionKey(clean)
        }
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
        val scanStarted = startScanning()

        if (!serverStarted && !scanStarted) {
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
        connectingPeerIDs.clear()
        centralSubscribers.clear()
        clientAttPayloadBytes.clear()
        serverAttPayloadBytes.clear()
        synchronized(clientWriteLock) {
            clientWriteQueues.clear()
            clientWritesInFlight.clear()
        }
        synchronized(serverNotifyLock) {
            serverNotifyQueues.clear()
            serverNotificationsInFlight.clear()
        }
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

    private fun chunkEnvelope(envelope: ByteArray, attPayloadBytes: Int): List<ByteArray> {
        if (envelope.size > MAX_ENVELOPE_BYTES) {
            onTransportError("BLE message exceeds the supported ${MAX_ENVELOPE_BYTES}-byte limit.")
            return emptyList()
        }
        if (envelope.size <= attPayloadBytes) {
            return listOf(envelope)
        }
        val maxBody = attPayloadBytes - CHUNK_HEADER_BYTES
        if (maxBody <= 0) {
            onTransportError("Bluetooth ATT payload is too small for mesh framing.")
            return emptyList()
        }
        val total = (envelope.size + maxBody - 1) / maxBody
        if (total > 255) {
            onTransportError("BLE message requires more chunks than the protocol supports.")
            return emptyList()
        }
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
        connectedGatts.forEach { (peerId, gatt) ->
            if (peerId != excludingPeerID) {
                val chunks = chunkEnvelope(
                    envelope,
                    clientAttPayloadBytes[peerId] ?: DEFAULT_ATT_PAYLOAD_BYTES,
                )
                for (chunk in chunks) {
                    val ch = gatt.getService(SERVICE_UUID)?.getCharacteristic(PACKET_CHAR_UUID) ?: return@forEach
                    enqueueClientWrite(gatt, chunk)
                }
            }
        }
        // Notify centrals subscribed to our GATT Server
        val server = gattServer
        val notifyChar = packetCharacteristic
        if (server != null && notifyChar != null) {
            centralSubscribers.forEach { (peerId, device) ->
                if (peerId != excludingPeerID) {
                    val chunks = chunkEnvelope(
                        envelope,
                        serverAttPayloadBytes[peerId] ?: DEFAULT_ATT_PAYLOAD_BYTES,
                    )
                    for (chunk in chunks) {
                        enqueueServerNotification(server, device, notifyChar, chunk)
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

    @Synchronized
    private fun reassembleChunk(chunk: ByteArray, peerId: String): ByteArray? {
        if (chunk.size < CHUNK_HEADER_BYTES) return null
        val now = System.currentTimeMillis()
        // Evict stale partial buffers
        reassemblyMap.entries.removeIf { now - it.value.createdAtMs > REASSEMBLY_TTL_MS }

        val buf = ByteBuffer.wrap(chunk)
        buf.get() // FRAME_CHUNK
        val msgId = buf.short.toInt() and 0xFFFF
        val index = buf.get().toInt() and 0xFF
        val total = buf.get().toInt() and 0xFF
        if (total == 0 || index >= total) return null

        val data = ByteArray(buf.remaining())
        buf.get(data)
        if (data.isEmpty()) return null

        val key = ReassemblyKey(peerId, msgId)
        if (!reassemblyMap.containsKey(key) && reassemblyMap.size >= MAX_REASSEMBLY_BUFFERS) {
            onTransportError("Too many incomplete BLE messages; dropping a new message.")
            return null
        }
        val entry = reassemblyMap.getOrPut(key) {
            ReassemblyBuffer(totalChunks = total, createdAtMs = now, chunks = arrayOfNulls(total))
        }
        if (entry.totalChunks != total || index >= entry.totalChunks) {
            reassemblyMap.remove(key)
            return null
        }
        if (entry.chunks[index] == null) {
            entry.chunks[index] = data
            entry.receivedCount++
        }
        if (entry.receivedCount < entry.totalChunks) return null
        reassemblyMap.remove(key)

        val totalSize = entry.chunks.sumOf { it?.size ?: 0 }
        if (totalSize > MAX_ENVELOPE_BYTES) {
            onTransportError("Reassembled BLE message exceeds the supported size.")
            return null
        }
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

        service.addCharacteristic(packetChar)
        gattServer = server
        packetCharacteristic = packetChar
        if (!server.addService(service)) {
            gattServer = null
            packetCharacteristic = null
            server.close()
            onTransportError("BLE GATT server rejected the Airloom service.")
            return false
        }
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
            if (connectedGatts.containsKey(addr) || !connectingPeerIDs.add(addr)) return
            runCatching {
                device.connectGatt(context, false, gattClientCallback, BluetoothDevice.TRANSPORT_LE)
            }.onFailure { error ->
                connectingPeerIDs.remove(addr)
                onTransportError("Failed to connect to nearby BLE peer: ${error.message ?: "unknown error"}")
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
                connectingPeerIDs.remove(addr)
                connectedGatts[addr] = gatt
                clientAttPayloadBytes[addr] = DEFAULT_ATT_PAYLOAD_BYTES
                onPeerCountChanged(connectedPeerCount)
                if (!gatt.requestMtu(247)) {
                    gatt.discoverServices()
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectingPeerIDs.remove(addr)
                connectedGatts.remove(addr)
                clientAttPayloadBytes.remove(addr)
                synchronized(clientWriteLock) {
                    clientWriteQueues.remove(addr)
                    clientWritesInFlight.remove(addr)
                }
                runCatching { gatt.close() }
                onPeerCountChanged(connectedPeerCount)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            val peerId = gatt.device?.address
            if (status == BluetoothGatt.GATT_SUCCESS && mtu > 3 && peerId != null) {
                clientAttPayloadBytes[peerId] = mtu - 3
            }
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

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onTransportError("BLE packet write failed (status $status).")
            }
            val peerId = gatt.device?.address ?: return
            finishClientWrite(gatt, peerId)
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (service.uuid != SERVICE_UUID) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onTransportError("BLE GATT service registration failed (status $status).")
            } else if (running.get()) {
                startAdvertising()
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val addr = device.address ?: return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> serverAttPayloadBytes[addr] = DEFAULT_ATT_PAYLOAD_BYTES
                BluetoothProfile.STATE_DISCONNECTED -> {
                    centralSubscribers.remove(addr)
                    serverAttPayloadBytes.remove(addr)
                    synchronized(serverNotifyLock) {
                        serverNotifyQueues.remove(addr)
                        serverNotificationsInFlight.remove(addr)
                    }
                    onPeerCountChanged(connectedPeerCount)
                }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            val addr = device.address ?: return
            if (mtu > 3) serverAttPayloadBytes[addr] = mtu - 3
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onTransportError("BLE packet notification failed (status $status).")
            }
            val peerId = device.address ?: return
            finishServerNotification(gattServer, device, packetCharacteristic, peerId)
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
    private fun enqueueClientWrite(gatt: BluetoothGatt, value: ByteArray) {
        val peerId = gatt.device?.address ?: return
        val shouldSend = synchronized(clientWriteLock) {
            clientWriteQueues.getOrPut(peerId) { ArrayDeque() }.addLast(value)
            clientWritesInFlight.add(peerId)
        }
        if (shouldSend) sendNextClientWrite(gatt, peerId)
    }

    @SuppressLint("MissingPermission")
    private fun sendNextClientWrite(gatt: BluetoothGatt, peerId: String) {
        val next = synchronized(clientWriteLock) {
            clientWriteQueues[peerId]?.peekFirst()
        }
        if (next == null) {
            synchronized(clientWriteLock) {
                clientWriteQueues.remove(peerId)
                clientWritesInFlight.remove(peerId)
            }
            return
        }
        val characteristic = gatt.getService(SERVICE_UUID)?.getCharacteristic(PACKET_CHAR_UUID)
        if (characteristic == null) {
            onTransportError("Connected BLE peer is missing the Airloom packet characteristic.")
            finishClientWrite(gatt, peerId)
            return
        }
        if (!writeCharacteristicCompat(gatt, characteristic, next)) {
            onTransportError("Unable to queue a BLE packet write.")
            finishClientWrite(gatt, peerId)
        }
    }

    private fun finishClientWrite(gatt: BluetoothGatt, peerId: String) {
        val hasMore = synchronized(clientWriteLock) {
            val queue = clientWriteQueues[peerId]
            queue?.pollFirst()
            if (queue.isNullOrEmpty()) {
                clientWriteQueues.remove(peerId)
                clientWritesInFlight.remove(peerId)
                false
            } else {
                true
            }
        }
        if (hasMore) sendNextClientWrite(gatt, peerId)
    }

    @SuppressLint("MissingPermission")
    private fun enqueueServerNotification(
        server: BluetoothGattServer,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        val peerId = device.address ?: return
        val shouldSend = synchronized(serverNotifyLock) {
            serverNotifyQueues.getOrPut(peerId) { ArrayDeque() }.addLast(value)
            serverNotificationsInFlight.add(peerId)
        }
        if (shouldSend) sendNextServerNotification(server, device, characteristic, peerId)
    }

    @SuppressLint("MissingPermission")
    private fun sendNextServerNotification(
        server: BluetoothGattServer?,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic?,
        peerId: String,
    ) {
        val next = synchronized(serverNotifyLock) {
            serverNotifyQueues[peerId]?.peekFirst()
        }
        if (next == null) {
            synchronized(serverNotifyLock) {
                serverNotifyQueues.remove(peerId)
                serverNotificationsInFlight.remove(peerId)
            }
            return
        }
        if (server == null || characteristic == null ||
            !notifyCharacteristicCompat(server, device, characteristic, next)
        ) {
            onTransportError("Unable to queue a BLE packet notification.")
            finishServerNotification(server, device, characteristic, peerId)
        }
    }

    private fun finishServerNotification(
        server: BluetoothGattServer?,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic?,
        peerId: String,
    ) {
        val hasMore = synchronized(serverNotifyLock) {
            val queue = serverNotifyQueues[peerId]
            queue?.pollFirst()
            if (queue.isNullOrEmpty()) {
                serverNotifyQueues.remove(peerId)
                serverNotificationsInFlight.remove(peerId)
                false
            } else {
                true
            }
        }
        if (hasMore) sendNextServerNotification(server, device, characteristic, peerId)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return gatt.writeCharacteristic(
                characteristic,
                value,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = value
            return gatt.writeCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun notifyCharacteristicCompat(
        server: BluetoothGattServer,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return server.notifyCharacteristicChanged(device, characteristic, false, value) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.value = value
            return server.notifyCharacteristicChanged(device, characteristic, false)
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
