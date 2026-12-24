package com.airloom.wrapper

/**
 * Pure-Kotlin IMA-ADPCM 4:1 audio codec for low-bandwidth BLE voice frames.
 *
 * Compresses 8 kHz 16-bit mono PCM (320 bytes / 20 ms = 128 kbps) down to
 * 84 bytes / 20 ms (~33.6 kbps) with zero external native dependencies.
 * Matches `DesktopApp/airloom_protocol.py` bit-for-bit.
 *
 * Encoded frame format:
 *   byte 0..1 : initial 16-bit signed PCM predictor (little-endian)
 *   byte 2    : initial step table index (bits 0..6), ADPCM marker (bit 7)
 *   byte 3    : PCM sample count (1..255)
 *   byte 4..N : packed 4-bit ADPCM nibbles (low nibble = first sample, high nibble = second sample)
 */
object AirloomAudioCodec {
    const val HEADER_BYTES = 4
    private const val ADPCM_FLAG = 0x80
    private const val LEGACY_ADPCM_MARKER: Byte = 0x41 // 'A'
    private const val LEGACY_FRAME_SAMPLES = 160

    private val INDEX_TABLE = intArrayOf(
        -1, -1, -1, -1, 2, 4, 6, 8,
        -1, -1, -1, -1, 2, 4, 6, 8,
    )

    private val STEP_TABLE = intArrayOf(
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

    /** Encodes 16-bit little-endian mono PCM into an IMA-ADPCM frame. */
    fun encode(pcmBytes: ByteArray): ByteArray {
        require(pcmBytes.size % 2 == 0) { "PCM data must contain whole 16-bit samples" }
        val sampleCount = pcmBytes.size / 2
        if (sampleCount == 0) return ByteArray(0)
        require(sampleCount <= 0xFF) { "ADPCM frames support at most 255 samples" }

        var predictor = readInt16Le(pcmBytes, 0)
        var stepIndex = 0

        val remainingSamples = sampleCount - 1
        val packedBytes = (remainingSamples + 1) / 2
        val out = ByteArray(HEADER_BYTES + packedBytes)
        out[0] = (predictor and 0xFF).toByte()
        out[1] = ((predictor shr 8) and 0xFF).toByte()
        out[2] = (stepIndex or ADPCM_FLAG).toByte()
        out[3] = sampleCount.toByte()

        var outIdx = HEADER_BYTES
        var pendingLowNibble = -1

        for (i in 1 until sampleCount) {
            val sample = readInt16Le(pcmBytes, i * 2)
            val step = STEP_TABLE[stepIndex]
            var diff = sample - predictor
            var nibble = 0
            if (diff < 0) {
                nibble = 8
                diff = -diff
            }
            var vpdiff = step shr 3
            if (diff >= step) {
                nibble = nibble or 4
                diff -= step
                vpdiff += step
            }
            val step2 = step shr 1
            if (diff >= step2) {
                nibble = nibble or 2
                diff -= step2
                vpdiff += step2
            }
            val step4 = step shr 2
            if (diff >= step4) {
                nibble = nibble or 1
                vpdiff += step4
            }

            predictor = if ((nibble and 8) != 0) predictor - vpdiff else predictor + vpdiff
            predictor = predictor.coerceIn(-32768, 32767)
            stepIndex = (stepIndex + INDEX_TABLE[nibble]).coerceIn(0, STEP_TABLE.lastIndex)

            if (pendingLowNibble == -1) {
                pendingLowNibble = nibble
            } else {
                out[outIdx++] = ((nibble shl 4) or pendingLowNibble).toByte()
                pendingLowNibble = -1
            }
        }
        if (pendingLowNibble != -1) {
            out[outIdx] = (pendingLowNibble and 0x0F).toByte()
        }
        return out
    }

    /**
     * Decodes an IMA-ADPCM frame back into 16-bit little-endian mono PCM.
     * If [frame] is not a valid ADPCM frame, returns it unchanged for raw-PCM compatibility.
     */
    fun decode(frame: ByteArray): ByteArray {
        if (frame.size < HEADER_BYTES) return frame

        var predictor = readInt16Le(frame, 0)
        val indexByte = frame[2].toInt() and 0xFF
        val hasCurrentHeader = (indexByte and ADPCM_FLAG) != 0
        val stepIndexByte = if (hasCurrentHeader) indexByte and ADPCM_FLAG.inv() else indexByte
        if (stepIndexByte !in STEP_TABLE.indices) return frame

        val sampleCount = when {
            hasCurrentHeader -> {
                val count = frame[3].toInt() and 0xFF
                val expectedSize = HEADER_BYTES + count / 2
                if (count == 0 || frame.size != expectedSize) return frame
                count
            }
            frame[3] == LEGACY_ADPCM_MARKER && frame.size == HEADER_BYTES + 80 ->
                LEGACY_FRAME_SAMPLES
            else -> return frame
        }
        var stepIndex = stepIndexByte

        val out = ByteArray(sampleCount * 2)
        writeInt16Le(out, 0, predictor)

        var outSample = 1
        for (i in HEADER_BYTES until frame.size) {
            val byteVal = frame[i].toInt() and 0xFF
            for (nibbleIndex in 0..1) {
                if (outSample >= sampleCount) break
                val nibble = (byteVal shr (nibbleIndex * 4)) and 0x0F
                val step = STEP_TABLE[stepIndex]
                var vpdiff = step shr 3
                if ((nibble and 4) != 0) vpdiff += step
                if ((nibble and 2) != 0) vpdiff += step shr 1
                if ((nibble and 1) != 0) vpdiff += step shr 2

                predictor = if ((nibble and 8) != 0) predictor - vpdiff else predictor + vpdiff
                predictor = predictor.coerceIn(-32768, 32767)
                stepIndex = (stepIndex + INDEX_TABLE[nibble]).coerceIn(0, STEP_TABLE.lastIndex)

                writeInt16Le(out, outSample * 2, predictor)
                outSample++
            }
        }
        return out
    }

    private fun readInt16Le(bytes: ByteArray, offset: Int): Int {
        val lo = bytes[offset].toInt() and 0xFF
        val hi = bytes[offset + 1].toInt()
        return (hi shl 8) or lo
    }

    private fun writeInt16Le(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }
}
