package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.data.payment.EvidenceSubmissionResult
import com.example.data.payment.IncomingShareDraft
import com.example.data.payment.PaymentOrder
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Displayed when a user shares a payment receipt (image, PDF, or text) into Hyper eSports
 * via the Android Sharesheet (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`).
 *
 * Strictly requires authenticated order selection & explicit submission. Never auto-credits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentEvidenceReceiverSheet(
    draft: IncomingShareDraft,
    eligibleOrders: List<PaymentOrder>,
    preselectedOrderId: String?,
    onDismiss: () -> Unit,
    onOpenFridaySupport: (String?) -> Unit = {},
    onSubmit: suspend (
        order: PaymentOrder,
        utr: String?,
        message: String?
    ) -> Result<EvidenceSubmissionResult>
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedOrderId by remember(preselectedOrderId, eligibleOrders) {
        mutableStateOf(
            preselectedOrderId?.takeIf { id -> eligibleOrders.any { it.id == id } }
                ?: if (eligibleOrders.size == 1) eligibleOrders.first().id else null
        )
    }
    var utrInput by remember(draft.extractedUtrHint) { mutableStateOf(draft.extractedUtrHint.orEmpty()) }
    var noteInput by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(draft.rejectedReason) }

    BackHandler(enabled = isSubmitting) { /* Prevent closing during active submission */ }

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ReceiptLong,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Submit Payment Evidence",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Balance updates only after backend verification completes",
                        style = MaterialTheme.typography.labelSmall,
                        color = HyperTheme.colors.mutedText
                    )
                }
            }

            // User-safe source verification status card
            draft.sourceResult?.let { source ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HyperTheme.colors.deepSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth().testTag("share_source_status_card")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = source.matchedAppName?.let { "${source.state.userLabel} · $it" }
                                ?: source.state.userLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = source.reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = HyperTheme.colors.supportingText
                        )
                        if (draft.extractedAmountHint != null || !draft.extractedStatusHint.isNullOrBlank()) {
                            val parts = buildList {
                                draft.extractedAmountHint?.let {
                                    add("Detected: ₹${String.format(Locale.US, "%.2f", it)}")
                                }
                                draft.extractedStatusHint?.takeIf { it.isNotBlank() }?.let {
                                    add("Status: $it")
                                }
                            }
                            if (parts.isNotEmpty()) {
                                Text(
                                    text = parts.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                        }
                        if (!source.state.isEligibleForStandardSubmit) {
                            HyperSecondaryButton(
                                text = "Need help? Open Support Assistant",
                                onClick = {
                                    val targetId = selectedOrderId ?: preselectedOrderId
                                    onDismiss()
                                    onOpenFridaySupport(targetId)
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                testTag = "share_open_friday_support_button"
                            )
                        }
                    }
                }
            }

            // Receipt preview
            val primary = draft.primaryFile
            if (primary != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = HyperTheme.colors.deepSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (primary.mimeType.startsWith("image/")) {
                            Image(
                                painter = rememberAsyncImagePainter(model = File(primary.localPath)),
                                contentDescription = "Shared receipt preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = primary.displayName,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${primary.mimeType.substringAfter('/').uppercase(Locale.US)} · ${formatKb(primary.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperTheme.colors.mutedText
                            )
                        }
                    }
                }
            } else if (!draft.textPayload.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = HyperTheme.colors.deepSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = draft.textPayload.take(260),
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.supportingText,
                        modifier = Modifier.padding(12.dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (errorMsg != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Order selection
            Text(
                text = "SELECT PAYMENT ORDER",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                ),
                color = HyperTheme.colors.mutedText
            )

            if (eligibleOrders.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HyperTheme.colors.deepSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No active payment sessions found awaiting a shared receipt. If you already paid on an expired session and your wallet was not credited, ask Friday Support Assistant for manual investigation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.supportingText
                        )
                        HyperSecondaryButton(
                            text = "Ask Friday Support Assistant",
                            onClick = {
                                onDismiss()
                                onOpenFridaySupport(preselectedOrderId)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "share_empty_open_friday_button"
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(eligibleOrders, key = { it.id }) { order ->
                        val selected = order.id == selectedOrderId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) HyperTheme.colors.elevatedSurface
                                    else HyperTheme.colors.deepSurface
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else HyperTheme.colors.subtleDivider,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable(role = Role.RadioButton) { selectedOrderId = order.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("share_order_option_${order.orderCode}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${order.orderCode} · ₹${String.format(Locale.US, "%.2f", order.amount)}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${order.status.displayLabel} · ${order.createdAtLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (draft.hasValidContent && eligibleOrders.isNotEmpty()) {
                HyperTextField(
                    value = utrInput,
                    onValueChange = { utrInput = it.take(64) },
                    label = "UTR / Reference (Optional)",
                    placeholder = "Enter 12-digit UTR if shown on receipt",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("share_utr_input")
                )

                HyperTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it.take(500) },
                    label = "Message (Optional)",
                    placeholder = "Add a note for the verifier",
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth().testTag("share_note_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HyperSecondaryButton(
                    text = "Cancel",
                    enabled = !isSubmitting,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    testTag = "share_cancel_button"
                )
                HyperPrimaryButton(
                    text = if (isSubmitting) "Submitting..." else "Submit Proof",
                    enabled = !isSubmitting && draft.hasValidContent && selectedOrderId != null,
                    onClick = {
                        val order = eligibleOrders.find { it.id == selectedOrderId } ?: return@HyperPrimaryButton
                        isSubmitting = true
                        errorMsg = null
                        scope.launch {
                            val res = onSubmit(
                                order,
                                utrInput.trim().takeIf { it.isNotEmpty() },
                                noteInput.trim().takeIf { it.isNotEmpty() }
                            )
                            isSubmitting = false
                            res.onFailure {
                                errorMsg = it.message ?: "Unable to submit evidence."
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    testTag = "share_submit_button"
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

private fun formatKb(bytes: Int): String =
    if (bytes >= 1024 * 1024) String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    else "${(bytes / 1024).coerceAtLeast(1)} KB"
