package com.airloom.wrapper

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AirloomCryptoTest {
    @Test
    fun derivesSameKeyForNormalizedSessionCode() {
        val key = AirloomCrypto.deriveSessionKey(" y9qz3x ")
        assertContentEquals(key, AirloomCrypto.deriveSessionKey("Y9QZ3X"))
        assertContentEquals(
            "9581bab2ff6c80903019aef735bc0fcf0f3a734275f645ae32a67d94828ccb3e"
                .chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray(),
            key,
        )
    }

    @Test
    fun authenticatedEncryptionRejectsTampering() {
        val key = AirloomCrypto.deriveSessionKey("Y9QZ3X")
        val plaintext = "airloom packet".toByteArray()
        val aad = byteArrayOf(1)
        val encrypted = AirloomCrypto.encrypt(plaintext, key, aad)

        assertContentEquals(plaintext, assertNotNull(AirloomCrypto.decrypt(encrypted, key, aad)))
        assertNull(AirloomCrypto.decrypt(encrypted, key, byteArrayOf(2)))
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        assertNull(AirloomCrypto.decrypt(encrypted, key, aad))
    }

    @Test
    fun decryptsDesktopAesGcmWireVector() {
        val key = AirloomCrypto.deriveSessionKey("Y9QZ3X")
        val sealed = "000102030405060708090a0b822bbf38a5e5b4d4b3f6491e624eefb035539c2cdf392076a249dcb42af2"
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

        assertContentEquals(
            "airloom packet".toByteArray(),
            assertNotNull(AirloomCrypto.decrypt(sealed, key, byteArrayOf(1))),
        )
    }

    @Test
    fun validatesSessionCodeAndFrameLength() {
        assertEquals(32, AirloomCrypto.deriveSessionKey("ABC123").size)
        assertFailsWith<IllegalArgumentException> { AirloomCrypto.deriveSessionKey("short") }
        assertFailsWith<IllegalArgumentException> { AirloomCrypto.deriveSessionKey("ÅBC123") }
        assertTrue(AirloomCrypto.decrypt(byteArrayOf(), ByteArray(32)) == null)
        assertFalse(AirloomCrypto.constantTimeEquals(byteArrayOf(1), byteArrayOf(2)))
    }
}
