package com.localledger.platform

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

actual object PlatformCrypto {
    private const val PBKDF2_ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    actual fun aesGcmEncryptWithPassphrase(plaintextUtf8: String, passphrase: String): EncryptedPayload {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty" }
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val key = deriveKey(passphrase, salt, PBKDF2_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plaintextUtf8.encodeToByteArray())

        val enc = Base64.getEncoder()
        return EncryptedPayload(
            saltBase64 = enc.encodeToString(salt),
            ivBase64 = enc.encodeToString(iv),
            cipherTextBase64 = enc.encodeToString(cipherBytes),
            iterations = PBKDF2_ITERATIONS
        )
    }

    actual fun aesGcmDecryptWithPassphrase(payload: EncryptedPayload, passphrase: String): String {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty" }
        val dec = Base64.getDecoder()
        val salt = dec.decode(payload.saltBase64)
        val iv = dec.decode(payload.ivBase64)
        val cipherBytes = dec.decode(payload.cipherTextBase64)
        val key = deriveKey(passphrase, salt, payload.iterations)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plainBytes = cipher.doFinal(cipherBytes)
        return plainBytes.decodeToString()
    }

    actual fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Random byte size must be positive" }
        return ByteArray(size).also { SecureRandom().nextBytes(it) }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
