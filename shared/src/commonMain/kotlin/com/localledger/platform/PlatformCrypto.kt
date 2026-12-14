package com.localledger.platform

expect object PlatformCrypto {
    fun aesGcmEncryptWithPassphrase(plaintextUtf8: String, passphrase: String): EncryptedPayload
    fun aesGcmDecryptWithPassphrase(payload: EncryptedPayload, passphrase: String): String
    fun secureRandomBytes(size: Int): ByteArray
}

data class EncryptedPayload(
    val saltBase64: String,
    val ivBase64: String,
    val cipherTextBase64: String,
    val iterations: Int
)
