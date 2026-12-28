package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.data.payment.IncomingEvidenceItem
import com.example.data.payment.hspvrs.ExtractedReceiptData
import com.example.data.payment.hspvrs.OcrProcessingStatus
import com.example.ui.theme.HyperTheme
import java.io.File
import java.util.Locale

/**
 * Displays a compact thumbnail/file badge with compression metadata for an uploaded or shared
 * payment receipt.
 */
@Composable
fun ReceiptFilePreviewCard(
    item: IncomingEvidenceItem,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = HyperTheme.colors.deepSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
            .fillMaxWidth()
            .testTag("receipt_file_preview_card")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (item.mimeType.startsWith("image/")) {
                Image(
                    painter = rememberAsyncImagePainter(model = File(item.localPath)),
                    contentDescription = "Payment receipt preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HyperTheme.colors.elevatedSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Description,
                        contentDescription = "PDF receipt",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeLabel = formatEvidenceBytes(item.sizeBytes.toLong())
                val formatLabel = item.mimeType.substringAfter('/').uppercase(Locale.US)
                val metaText = item.compressionMetadata?.let { meta ->
                    if (!meta.skippedAggressiveCompression && meta.originalSizeBytes > meta.compressedSizeBytes) {
                        "$formatLabel · $sizeLabel (optimized from ${formatEvidenceBytes(meta.originalSizeBytes)})"
                    } else {
                        "$formatLabel · $sizeLabel · Original kept"
                    }
                } ?: "$formatLabel · $sizeLabel"
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = HyperTheme.colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Clean, user-friendly summary of structured fields extracted by Google ML Kit.
 * Never dumps raw OCR text or claims a payment is verified/credited.
 */
@Composable
fun ExtractedReceiptSummaryCard(
    extracted: ExtractedReceiptData,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = HyperTheme.colors.deepSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
            .fillMaxWidth()
            .testTag("extracted_receipt_summary_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DocumentScanner,
                        contentDescription = null,
                        tint = HyperTheme.colors.supportingText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "EXTRACTED DETAILS",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = HyperTheme.colors.mutedText
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = HyperTheme.colors.elevatedSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                ) {
                    Text(
                        text = extracted.ocrStatus.userLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (extracted.ocrStatus == OcrProcessingStatus.OCR_FAILED) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = HyperTheme.colors.supportingText,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Text couldn't be read automatically. You can still enter your UTR below and submit this screenshot for manual admin verification.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = HyperTheme.colors.supportingText
                    )
                }
            } else {
                val rows = buildList<Pair<String, String>> {
                    extracted.amount.value?.let {
                        add("Amount" to "₹${String.format(Locale.US, "%.2f", it)}")
                    }
                    extracted.bestReference?.let {
                        add("UTR / Ref" to it)
                    }
                    val dateTimeParts = listOfNotNull(
                        extracted.transactionDate.value?.takeIf { it.isNotBlank() },
                        extracted.transactionTime.value?.takeIf { it.isNotBlank() }
                    )
                    if (dateTimeParts.isNotEmpty()) {
                        add("Date & Time" to dateTimeParts.joinToString(" · "))
                    } else if (!extracted.transactionTimeRaw.value.isNullOrBlank()) {
                        add("Date & Time" to extracted.transactionTimeRaw.value)
                    }
                    extracted.beneficiaryUpiId.value?.takeIf { it.isNotBlank() }?.let {
                        add("Receiver UPI" to it)
                    } ?: extracted.beneficiaryName.value?.takeIf { it.isNotBlank() }?.let {
                        add("Receiver" to it)
                    }
                    extracted.payerUpiId.value?.takeIf { it.isNotBlank() }?.let {
                        add("Payer UPI" to it)
                    } ?: extracted.payerName.value?.takeIf { it.isNotBlank() }?.let {
                        add("Payer" to it)
                    }
                    if (extracted.appFamily.displayName != "Generic UPI") {
                        add("App" to extracted.appFamily.displayName)
                    }
                    extracted.paymentStatus.value?.let { status ->
                        add("Receipt Says" to status.name.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) })
                    }
                }
                if (rows.isEmpty()) {
                    Text(
                        text = "No structured fields detected yet. You can enter the UTR below and submit for manual review.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = HyperTheme.colors.supportingText
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        rows.forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HyperTheme.colors.mutedText
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 12.dp)
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "Extracted for reference only. Admin verifies payment before crediting wallet.",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

fun formatEvidenceBytes(bytes: Long): String =
    if (bytes >= 1024L * 1024L) String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    else "${(bytes / 1024L).coerceAtLeast(1L)} KB"
