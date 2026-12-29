package com.example.data.dsu

import android.util.Base64
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Cryptographic & anti-replay verifier for DSU v2.0 configuration bundles.
 *
 * Security invariants:
 * - Always verifies SHA-256 over the exact UTF-8 bytes of `payloadRaw` BEFORE parsing JSON.
 * - Uses constant-time digest comparison.
 * - Verifies asymmetric `SHA256withECDSA` (P-256) signatures using ONLY public keys
 *   (never stores or requests private signing keys on Android).
 * - Rejects revoked signing keys, expired bundles, and version downgrades unless an
 *   explicit authorized rollback is delivered with a newer monotonic bundle_version.
 */
object DsuCryptoVerifier {

    const val ALG_ECDSA_P256_SHA256 = "ECDSA_P256_SHA256"
    const val ALG_NONE = "NONE"

    data class VerificationOutcome(
        val accepted: Boolean,
        val status: DsuVerificationStatus,
        val errorCode: String? = null
    )

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }

    fun sha256Hex(utf8Text: String): String = sha256Hex(utf8Text.toByteArray(Charsets.UTF_8))

    /**
     * Verifies integrity, optional ECDSA signature, expiry, and anti-replay monotonicity.
     */
    fun verifyBundleEnvelope(
        envelope: DsuBundleEnvelope,
        currentAppliedVersion: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
        allowUnsignedBaseline: Boolean = true,
        base64Decoder: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
        pinnedPublicKeyPem: String? = null
    ): VerificationOutcome {
        val rawBytes = envelope.payloadRaw.toByteArray(Charsets.UTF_8)
        if (rawBytes.isEmpty() || rawBytes.size > DSU_MAX_PAYLOAD_BYTES) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_INVALID_SCHEMA, "payload_size_out_of_bounds")
        }

        // 1. Constant-time SHA-256 integrity verification over exact raw UTF-8 bytes
        val expectedHex = envelope.integrityChecksum.trim().lowercase(Locale.ROOT)
        if (expectedHex.length != 64 || !expectedHex.all { it in '0'..'9' || it in 'a'..'f' }) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_CHECKSUM_MISMATCH, "invalid_checksum_format")
        }
        val actualBytes = MessageDigest.getInstance("SHA-256").digest(rawBytes)
        val expectedBytes = hexToBytes(expectedHex)
        if (!MessageDigest.isEqual(actualBytes, expectedBytes)) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_CHECKSUM_MISMATCH, "sha256_mismatch")
        }

        // 2. Expiry check (reject stale/expired bundles)
        val expiresAtMs = parseIsoTimestampMs(envelope.expiresAt)
        if (expiresAtMs != null && nowEpochMs > expiresAtMs) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_EXPIRED, "bundle_expired")
        }

        // 3. Monotonic replay/downgrade protection
        if (currentAppliedVersion > 0 && envelope.bundleVersion < currentAppliedVersion) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_DOWNGRADE, "version_downgrade_rejected")
        }

        // 4. Signing key revocation check
        if (envelope.signingKeyStatus.equals("revoked", ignoreCase = true)) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_KEY_REVOKED, "signing_key_revoked")
        }

        // 5. Asymmetric signature check when present or algorithm is declared
        val algorithm = envelope.signatureAlgorithm.trim().uppercase(Locale.ROOT)
        val hasSignature = !envelope.signatureBase64.isNullOrBlank()

        if (algorithm == ALG_ECDSA_P256_SHA256 || hasSignature) {
            if (algorithm != ALG_ECDSA_P256_SHA256) {
                return VerificationOutcome(false, DsuVerificationStatus.REJECTED_SIGNATURE_INVALID, "unsupported_signature_algorithm")
            }
            val keyPem = pinnedPublicKeyPem ?: envelope.signingPublicKeyPem
            if (keyPem.isNullOrBlank() || envelope.signatureBase64.isNullOrBlank()) {
                return VerificationOutcome(false, DsuVerificationStatus.REJECTED_SIGNATURE_INVALID, "missing_signature_or_key")
            }
            val sigOk = runCatching {
                val publicKey = parseEcPublicKeyPem(keyPem, base64Decoder)
                val sigBytes = base64Decoder(envelope.signatureBase64)
                val verifier = Signature.getInstance("SHA256withECDSA")
                verifier.initVerify(publicKey)
                verifier.update(rawBytes)
                verifier.verify(sigBytes)
            }.getOrDefault(false)

            return if (sigOk) {
                VerificationOutcome(true, DsuVerificationStatus.SIGNATURE_VERIFIED)
            } else {
                VerificationOutcome(false, DsuVerificationStatus.REJECTED_SIGNATURE_INVALID, "ecdsa_signature_invalid")
            }
        }

        // 6. Unsigned checksum-verified baseline (allowed only until owner provisions signing key)
        if (!allowUnsignedBaseline) {
            return VerificationOutcome(false, DsuVerificationStatus.REJECTED_SIGNATURE_INVALID, "signature_required")
        }
        return VerificationOutcome(true, DsuVerificationStatus.CHECKSUM_VERIFIED)
    }

    internal fun parseEcPublicKeyPem(
        pem: String,
        base64Decoder: (String) -> ByteArray
    ): PublicKey {
        val cleaned = pem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s+".toRegex(), "")
        val der = base64Decoder(cleaned)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            out[i] = ((hi shl 4) + lo).toByte()
        }
        return out
    }

    internal fun parseIsoTimestampMs(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank() || value.equals("null", ignoreCase = true)) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                val fmt = SimpleDateFormat(pattern, Locale.US)
                fmt.timeZone = TimeZone.getTimeZone("UTC")
                fmt.isLenient = false
                fmt.parse(value)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
