package com.example.data.auth

import java.security.MessageDigest
import java.security.SecureRandom

data class GoogleNoncePair(
    val rawNonce: String,
    val hashedNonce: String
)

object GoogleNonceHelper {
    private val secureRandom = SecureRandom()

    /**
     * Generates a cryptographically strong raw nonce and its lowercase SHA-256 hex digest.
     * Pass [hashedNonce] to Credential Manager and [rawNonce] to Supabase `id_token` exchange
     * so Supabase cryptographically verifies the Google ID token nonce.
     */
    fun generate(): GoogleNoncePair {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val raw = bytes.toHexString()
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return GoogleNoncePair(
            rawNonce = raw,
            hashedNonce = digest.toHexString()
        )
    }

    internal fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .toHexString()

    private fun ByteArray.toHexString(): String {
        val chars = CharArray(size * 2)
        val hex = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}
