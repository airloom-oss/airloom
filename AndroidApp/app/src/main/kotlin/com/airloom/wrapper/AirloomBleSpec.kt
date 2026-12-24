package com.airloom.wrapper

import java.util.UUID

/**
 * Shared Bluetooth Low Energy (BLE) specification used by ALL Airloom platforms:
 * Windows (PC / WinRT), macOS (CoreBluetooth), Linux (BlueZ), Android, and iOS.
 *
 * Every platform frames packets identically via `AirloomCore` (14-byte header + payload)
 * and exchanges raw encoded `AirloomPacket` bytes over these GATT UUIDs.
 */
object AirloomBleSpec {
    /** Primary Airloom Mesh GATT Service UUID */
    val SERVICE_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-47A8-9B0C-1D2E3F4A5B6C")

    /** Write/Notify characteristic for encoded AirloomPacket frames */
    val PACKET_CHARACTERISTIC_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-47A8-9B0C-1D2E3F4A5B6D")

    /** Reserved for future non-secret discovery metadata; the GATT server does not expose it. */
    val SESSION_CHARACTERISTIC_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-47A8-9B0C-1D2E3F4A5B6E")

    /** Recommended BLE 5.0 ATT MTU payload chunk size (safe across WinRT/CoreBluetooth/BlueZ) */
    const val DEFAULT_MTU_PAYLOAD_BYTES = 180

    /** Matches AirloomCore 14-byte header + 320-byte 8 kHz 20 ms PCM audio payload */
    const val MAX_PACKET_BYTES = 334

    /** Human-readable platform list supported over universal BLE */
    val SUPPORTED_PLATFORMS = listOf("PC", "Mac", "Linux", "iPhone", "Android")
}
