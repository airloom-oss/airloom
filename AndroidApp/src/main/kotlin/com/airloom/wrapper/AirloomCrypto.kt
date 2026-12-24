package com.airloom.wrapper

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Per-session authenticated encryption (AES-256-GCM) for BLE payloads.
 *
 * Derives a 256-bit session key from the shared 6-character session code using
 * HKDF-SHA256 (extract + expand with a fixed domain-separation salt/info).
 *
 * Wire format of an encrypted frame:
 *   [12-byte random IV][ciphertext || 16-byte GCM authentication tag]
 */
object AirloomCrypto {
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val HKDF_SALT = "airloom-ble-mesh-v1".toByteArray(Charsets.UTF_8)
    private val HKDF_INFO = "airloom-session-aead-key".toByteArray(Charsets.UTF_8)
    private val secureRandom = SecureRandom()

    /** Derives a 32-byte AES-256 key from a six-character ASCII session code. */
    fun deriveSessionKey(sessionCode: String): ByteArray {
        val normalized = sessionCode.trim().uppercase(Locale.US)
        require(normalized.matches(Regex("[A-Z0-9]{6}"))) {
            "Session code must contain exactly six ASCII letters or digits"
        }
        val ikm = normalized.toByteArray(Charsets.UTF_8)

        // HKDF-Extract: PRK = HMAC-SHA256(salt, IKM)
        val prk = hmacSha256(HKDF_SALT, ikm)
        // HKDF-Expand (single 32-byte block): T(1) = HMAC-SHA256(PRK, info || 0x01)
        val infoWithCounter = ByteArray(HKDF_INFO.size + 1)
        System.arraycopy(HKDF_INFO, 0, infoWithCounter, 0, HKDF_INFO.size)
        infoWithCounter[HKDF_INFO.size] = 0x01
        return hmacSha256(prk, infoWithCounter).copyOf(KEY_BYTES)
    }

    /** Encrypts [plaintext] with AES-256-GCM and optional [aad]. Returns `[12B IV][ciphertext+tag]`. */
    fun encrypt(plaintext: ByteArray, key: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == KEY_BYTES) { "Key must be $KEY_BYTES bytes" }
        val iv = ByteArray(IV_BYTES)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plaintext)

        return ByteBuffer.allocate(IV_BYTES + ciphertext.size)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    /**
     * Decrypts a frame produced by [encrypt].
     * Returns null if authentication fails or input is truncated.
     */
    fun decrypt(sealed: ByteArray, key: ByteArray, aad: ByteArray? = null): ByteArray? {
        if (key.size != KEY_BYTES || sealed.size < IV_BYTES + (TAG_BITS / 8)) {
            return null
        }
        return runCatching {
            val iv = sealed.copyOfRange(0, IV_BYTES)
            val ciphertext = sealed.copyOfRange(IV_BYTES, sealed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            if (aad != null && aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            cipher.doFinal(ciphertext)
        }.getOrNull()
    }

    /** Constant-time byte array equality check. */
    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
