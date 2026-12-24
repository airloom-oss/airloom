package com.airloom.wrapper

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AirloomAudioCodecTest {
    @Test
    fun encodesAndDecodesExactSampleCount() {
        val pcm = ByteArray(320) { index -> (index * 37).toByte() }

        val encoded = AirloomAudioCodec.encode(pcm)
        val decoded = AirloomAudioCodec.decode(encoded)

        assertEquals(84, encoded.size)
        assertEquals(pcm.size, decoded.size)
        assertEquals(pcm[0], decoded[0])
        assertEquals(pcm[1], decoded[1])
    }

    @Test
    fun preservesSingleSampleAndRawPcmCompatibility() {
        val singleSample = byteArrayOf(0x34, 0x12)
        assertContentEquals(singleSample, AirloomAudioCodec.decode(AirloomAudioCodec.encode(singleSample)))

        val rawPcm = ByteArray(320) { it.toByte() }
        assertContentEquals(rawPcm, AirloomAudioCodec.decode(rawPcm))
    }

    @Test
    fun matchesDesktopWireBytesAndHandlesOddSampleCounts() {
        val samples = shortArrayOf(0, 1000, -1000, 32767, -32768, 12345, -23456, 1)
        val pcm = ByteArray(samples.size * 2)
        samples.forEachIndexed { index, sample ->
            pcm[index * 2] = sample.toByte()
            pcm[index * 2 + 1] = (sample.toInt() shr 8).toByte()
        }
        assertContentEquals(
            byteArrayOf(0, 0, 0x80.toByte(), 8, 0xF7.toByte(), 0xF7.toByte(), 0xF7.toByte(), 2),
            AirloomAudioCodec.encode(pcm),
        )

        for (sampleCount in listOf(1, 2, 159, 255)) {
            val oddLengthPcm = ByteArray(sampleCount * 2)
            assertEquals(oddLengthPcm.size, AirloomAudioCodec.decode(AirloomAudioCodec.encode(oddLengthPcm)).size)
        }
    }

    @Test
    fun rejectsInvalidPcmLengthsAndOversizedFrames() {
        assertFailsWith<IllegalArgumentException> { AirloomAudioCodec.encode(byteArrayOf(1)) }
        assertFailsWith<IllegalArgumentException> { AirloomAudioCodec.encode(ByteArray(512)) }
    }
}
