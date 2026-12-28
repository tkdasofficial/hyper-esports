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
 * Safely ingests `content://` URIs from Android Sharesheet or zero-permission Photo Picker
 * into app-private storage, runs smart adaptive image compression for upload, and keeps the
 * crisp original temporarily when beneficial for on-device ML Kit OCR.
 *
 * Enforces strict size limits and magic-byte sniffing instead of trusting file extensions or
 * reported MIME headers alone.
 */
object PaymentEvidenceStorage {

    const val MAX_PAYMENT_EVIDENCE_BYTES = 5 * 1024 * 1024 // 5 MB upload ceiling
    const val MAX_RAW_INPUT_IMAGE_BYTES = 20 * 1024 * 1024 // Allow large original photos before adaptive compression
    const val MAX_SUPPORT_IMAGE_BYTES = 1 * 1024 * 1024    // 1 MB strict for Support Assistant (+)

    val PAYMENT_ALLOWED_MIMES = setOf("image/jpeg", "image/png", "image/webp", "application/pdf")
    val PAYMENT_DECODABLE_INPUT_MIMES = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "application/pdf")
    val SUPPORT_ALLOWED_MIMES = setOf("image/jpeg", "image/png")

    private const val CACHE_DIR_NAME = "evidence_cache"

    suspend fun ingestFromUri(
        context: Context,
        uri: Uri,
        maxBytes: Int = MAX_PAYMENT_EVIDENCE_BYTES,
        allowedMimes: Set<String> = PAYMENT_ALLOWED_MIMES,
        enableAdaptiveCompression: Boolean = (allowedMimes == PAYMENT_ALLOWED_MIMES)
    ): EvidenceValidationResult = withContext(Dispatchers.IO) {
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "content" && scheme != "file") {
            return@withContext EvidenceValidationResult.Invalid("Unsupported file source.")
        }
        val resolver = context.contentResolver
        val displayName = resolveDisplayName(context, uri)
        val readCap = if (enableAdaptiveCompression) MAX_RAW_INPUT_IMAGE_BYTES else maxBytes
        val rawBytes = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                readCapped(input, readCap)
            }
        }.getOrNull() ?: return@withContext EvidenceValidationResult.Invalid("Unable to read the selected file.")

        if (rawBytes.isEmpty()) {
            return@withContext EvidenceValidationResult.Invalid("Selected file is empty.")
        }
        if (rawBytes.size > readCap) {
            val limitLabel = if (readCap >= 1024 * 1024) "${readCap / (1024 * 1024)} MB" else "${readCap / 1024} KB"
            return@withContext EvidenceValidationResult.Invalid("File is too large. Maximum allowed size is $limitLabel.")
        }

        val sniffedMime = sniffMimeType(rawBytes)
            ?: return@withContext EvidenceValidationResult.Invalid(
                if (allowedMimes == SUPPORT_ALLOWED_MIMES) {
                    "Only PNG, JPG, or JPEG images are allowed."
                } else {
                    "Unsupported file type. Select a PNG, JPG, WebP, HEIC image or PDF receipt."
                }
            )

        val acceptedInputs = if (enableAdaptiveCompression) PAYMENT_DECODABLE_INPUT_MIMES else allowedMimes
        if (sniffedMime !in acceptedInputs) {
            return@withContext EvidenceValidationResult.Invalid(
                if (allowedMimes == SUPPORT_ALLOWED_MIMES) {
                    "Only PNG, JPG, or JPEG images are allowed."
                } else {
                    "Only PNG, JPG, WebP, HEIC images and PDF files are allowed."
                }
            )
        }

        // PDFs cannot be compressed via BitmapFactory — enforce upload cap directly.
        if (sniffedMime == "application/pdf" && rawBytes.size > maxBytes) {
            val limitLabel = if (maxBytes >= 1024 * 1024) "${maxBytes / (1024 * 1024)} MB" else "${maxBytes / 1024} KB"
            return@withContext EvidenceValidationResult.Invalid("PDF is too large. Maximum allowed size is $limitLabel.")
        }

        val ext = when (sniffedMime) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "application/pdf" -> "pdf"
            else -> "bin"
        }

        val cacheDir = File(context.filesDir, CACHE_DIR_NAME).apply { mkdirs() }
        val baseId = UUID.randomUUID().toString()
        val originalFile = File(cacheDir, "$baseId.$ext")
        runCatching { originalFile.writeBytes(rawBytes) }.getOrElse {
            return@withContext EvidenceValidationResult.Invalid("Failed to cache receipt securely on device.")
        }

        if (!enableAdaptiveCompression || sniffedMime == "application/pdf") {
            return@withContext EvidenceValidationResult.Valid(
                IncomingEvidenceItem(
                    localPath = originalFile.absolutePath,
                    displayName = displayName.ifBlank { "receipt.$ext" }.take(80),
                    mimeType = sniffedMime,
                    sizeBytes = rawBytes.size,
                    sha256Hex = sha256Hex(rawBytes),
                    ocrSourcePath = originalFile.absolutePath
                )
            )
        }

        // Smart adaptive compression: preserve crisp original file for ML Kit OCR when different
        val compression = ReceiptImageCompressor.compress(
            sourceFile = originalFile,
            sourceMimeType = sniffedMime,
            outputDir = cacheDir,
            outputBaseName = "${baseId}_upload"
        )
        when (compression) {
            is ImageCompressionResult.Failed -> {
                originalFile.delete()
                EvidenceValidationResult.Invalid(compression.reason)
            }
            is ImageCompressionResult.Success -> {
                val uploadFile = compression.outputFile
                val uploadBytes = runCatching { uploadFile.readBytes() }.getOrNull()
                if (uploadBytes == null || uploadBytes.isEmpty()) {
                    originalFile.delete()
                    if (uploadFile.absolutePath != originalFile.absolutePath) uploadFile.delete()
                    return@withContext EvidenceValidationResult.Invalid("Failed to read optimized receipt image.")
                }
                if (uploadBytes.size > maxBytes) {
                    originalFile.delete()
                    if (uploadFile.absolutePath != originalFile.absolutePath) uploadFile.delete()
                    return@withContext EvidenceValidationResult.Invalid("Receipt image is too large even after compression. Please crop or select a smaller screenshot.")
                }
                val finalMime = compression.metadata.outputMimeType
                if (finalMime !in allowedMimes) {
                    originalFile.delete()
                    if (uploadFile.absolutePath != originalFile.absolutePath) uploadFile.delete()
                    return@withContext EvidenceValidationResult.Invalid("Unable to convert image to a supported receipt format.")
                }
                val ocrPath = if (uploadFile.absolutePath != originalFile.absolutePath) {
                    originalFile.absolutePath
                } else {
                    uploadFile.absolutePath
                }
                val uploadName = displayName.ifBlank { "receipt.${if (finalMime == "image/jpeg") "jpg" else ext}" }
                    .let { rawName ->
                        if (finalMime == "image/jpeg" && !rawName.endsWith(".jpg", true) && !rawName.endsWith(".jpeg", true)) {
                            rawName.substringBeforeLast('.') + ".jpg"
                        } else rawName
                    }.take(80)

                EvidenceValidationResult.Valid(
                    IncomingEvidenceItem(
                        localPath = uploadFile.absolutePath,
                        displayName = uploadName,
                        mimeType = finalMime,
                        sizeBytes = uploadBytes.size,
                        sha256Hex = sha256Hex(uploadBytes),
                        ocrSourcePath = ocrPath,
                        compressionMetadata = compression.metadata
                    )
                )
            }
        }
    }

    fun readBytesIfExists(localPath: String): ByteArray? = runCatching {
        val file = File(localPath)
        if (file.exists() && file.isFile) file.readBytes() else null
    }.getOrNull()

    fun deleteFile(localPath: String?) {
        if (localPath.isNullOrBlank()) return
        runCatching { File(localPath).delete() }
    }

    fun cleanupItem(item: IncomingEvidenceItem?) {
        if (item == null) return
        deleteFile(item.localPath)
        if (!item.ocrSourcePath.isNullOrBlank() && item.ocrSourcePath != item.localPath) {
            deleteFile(item.ocrSourcePath)
        }
    }

    fun clearCache(context: Context) {
        runCatching {
            val dir = File(context.filesDir, CACHE_DIR_NAME)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    /** Magic-byte signature detection for PNG, JPEG, WebP, HEIC/HEIF, and PDF. */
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

        // ISO Base Media File Format (HEIC / HEIF)
        if (bytes.size >= 12 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
        ) {
            val brand = String(bytes, 8, 4, Charsets.US_ASCII).lowercase(Locale.US)
            if (brand in setOf("heic", "heix", "hevc", "hevx")) return "image/heic"
            if (brand in setOf("heim", "heis", "hevm", "hevs", "mif1", "msf1")) return "image/heif"
        }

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
