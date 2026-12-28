package com.example.data.payment

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

sealed interface EvidenceValidationResult {
    data class Valid(val item: IncomingEvidenceItem) : EvidenceValidationResult
    data class Invalid(val reason: String) : EvidenceValidationResult
}

/**
 * Safely ingests `content://` URIs from Android Sharesheet or Photo Picker into app-private
 * storage immediately (so temporary URI grants cannot expire across background/process kill).
 *
 * Enforces strict size limits and magic-byte sniffing instead of trusting file extensions or
 * reported MIME headers alone.
 */
object PaymentEvidenceStorage {

    const val MAX_PAYMENT_EVIDENCE_BYTES = 5 * 1024 * 1024 // 5 MB
    const val MAX_SUPPORT_IMAGE_BYTES = 1 * 1024 * 1024    // 1 MB strict for Support Assistant (+)

    val PAYMENT_ALLOWED_MIMES = setOf("image/jpeg", "image/png", "image/webp", "application/pdf")
    val SUPPORT_ALLOWED_MIMES = setOf("image/jpeg", "image/png")

    private const val CACHE_DIR_NAME = "evidence_cache"

    suspend fun ingestFromUri(
        context: Context,
        uri: Uri,
        maxBytes: Int = MAX_PAYMENT_EVIDENCE_BYTES,
        allowedMimes: Set<String> = PAYMENT_ALLOWED_MIMES
    ): EvidenceValidationResult = withContext(Dispatchers.IO) {
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "content" && scheme != "file") {
            return@withContext EvidenceValidationResult.Invalid("Unsupported file source.")
        }
        val resolver = context.contentResolver
        val displayName = resolveDisplayName(context, uri)
        val rawBytes = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                readCapped(input, maxBytes)
            }
        }.getOrNull() ?: return@withContext EvidenceValidationResult.Invalid("Unable to read the selected file.")

        if (rawBytes.isEmpty()) {
            return@withContext EvidenceValidationResult.Invalid("Selected file is empty.")
        }
        if (rawBytes.size > maxBytes) {
            val limitLabel = if (maxBytes >= 1024 * 1024) "${maxBytes / (1024 * 1024)} MB" else "${maxBytes / 1024} KB"
            return@withContext EvidenceValidationResult.Invalid("File is too large. Maximum allowed size is $limitLabel.")
        }

        val sniffedMime = sniffMimeType(rawBytes)
            ?: return@withContext EvidenceValidationResult.Invalid(
                if (allowedMimes == SUPPORT_ALLOWED_MIMES) {
                    "Only PNG, JPG, or JPEG images are allowed."
                } else {
                    "Unsupported file type. Share a PNG, JPG, WebP image or PDF receipt."
                }
            )

        if (sniffedMime !in allowedMimes) {
            return@withContext EvidenceValidationResult.Invalid(
                if (allowedMimes == SUPPORT_ALLOWED_MIMES) {
                    "Only PNG, JPG, or JPEG images are allowed."
                } else {
                    "Only PNG, JPG, WebP images and PDF files are allowed."
                }
            )
        }

        val ext = when (sniffedMime) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "application/pdf" -> "pdf"
            else -> "bin"
        }

        val cacheDir = File(context.filesDir, CACHE_DIR_NAME).apply { mkdirs() }
        val fileName = "${UUID.randomUUID()}.$ext"
        val outFile = File(cacheDir, fileName)
        runCatching { outFile.writeBytes(rawBytes) }.getOrElse {
            return@withContext EvidenceValidationResult.Invalid("Failed to cache receipt securely on device.")
        }

        EvidenceValidationResult.Valid(
            IncomingEvidenceItem(
                localPath = outFile.absolutePath,
                displayName = displayName.ifBlank { "receipt.$ext" }.take(80),
                mimeType = sniffedMime,
                sizeBytes = rawBytes.size,
                sha256Hex = sha256Hex(rawBytes)
            )
        )
    }

    fun readBytesIfExists(localPath: String): ByteArray? = runCatching {
        val file = File(localPath)
        if (file.exists() && file.isFile) file.readBytes() else null
    }.getOrNull()

    fun deleteFile(localPath: String?) {
        if (localPath.isNullOrBlank()) return
        runCatching { File(localPath).delete() }
    }

    fun clearCache(context: Context) {
        runCatching {
            val dir = File(context.filesDir, CACHE_DIR_NAME)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    /** Magic-byte signature detection for PNG, JPEG, WebP, and PDF. */
    fun sniffMimeType(bytes: ByteArray): String? {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) return "image/png"

        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) return "image/jpeg"

        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) return "image/webp"

        if (bytes.size >= 5 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[4] == '-'.code.toByte()
        ) return "application/pdf"

        return null
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun readCapped(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                return ByteArray(maxBytes + 1)
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx).orEmpty() else ""
            } else ""
        }.orEmpty()
    }.getOrDefault("")
}
