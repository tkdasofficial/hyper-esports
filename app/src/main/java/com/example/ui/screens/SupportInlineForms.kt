package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.data.model.SupportTicket
import com.example.data.payment.EvidenceSubmissionResult
import com.example.data.payment.EvidenceValidationResult
import com.example.data.payment.IncomingEvidenceItem
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.payment.PaymentOrder
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun InlineSupportTicketCard(
    submitted: Boolean,
    onSubmit: suspend (subject: String, category: String, message: String) -> Result<SupportTicket>,
    onSubmitted: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var subject by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("General") }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    val categories = listOf("General", "Account", "Tournament", "Wallet", "Fair Play")

    FormCardShell(
        icon = Icons.Outlined.SupportAgent,
        title = "Support Request Form",
        subtitle = if (submitted) "Submitted" else "Complete details below so our team can assist you."
    ) {
        if (submitted) {
            SubmittedBanner("Support ticket submitted. Our team will respond shortly.")
        } else {
            HyperTextField(
                value = subject,
                onValueChange = { subject = it.take(120); error = null },
                label = "Subject",
                placeholder = "Brief summary of your issue",
                testTag = "inline_ticket_subject"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.take(3).forEach { cat ->
                    val active = category == cat
                    Surface(
                        onClick = { category = cat },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface,
                        border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cat,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (active) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            HyperTextField(
                value = message,
                onValueChange = { message = it.take(1000); error = null },
                label = "Message",
                placeholder = "Explain the issue clearly",
                singleLine = false,
                testTag = "inline_ticket_message"
            )
            error?.let { ErrorInline(it) }
            HyperPrimaryButton(
                text = if (isSubmitting) "Submitting..." else "Submit Support Request",
                enabled = !isSubmitting,
                onClick = {
                    val s = subject.trim()
                    val m = message.trim()
                    if (s.length < 4 || m.length < 10) {
                        error = "Enter a subject (min 4 chars) and message (min 10 chars)."
                        return@HyperPrimaryButton
                    }
                    isSubmitting = true
                    error = null
                    scope.launch {
                        val res = onSubmit(s, category, m)
                        isSubmitting = false
                        res.onSuccess { ticket ->
                            onSubmitted("Ticket ${ticket.id.take(8).uppercase()} submitted.")
                        }.onFailure { err ->
                            error = err.message ?: "Unable to submit support ticket."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "inline_ticket_submit_button"
            )
        }
    }
}

@Composable
fun InlineBugReportCard(
    submitted: Boolean,
    onSubmit: suspend (title: String, description: String, steps: String?, attachment: IncomingEvidenceItem?) -> Result<String>,
    onSubmitted: (String) -> Unit
) {
    BugReportFormBody(
        submitted = submitted,
        onSubmit = onSubmit,
        onSubmitted = onSubmitted
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BugReportModalSheet(
    onDismiss: () -> Unit,
    onSubmit: suspend (title: String, description: String, steps: String?, attachment: IncomingEvidenceItem?) -> Result<String>,
    onSubmitted: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BugReportFormBody(
                submitted = false,
                onSubmit = onSubmit,
                onSubmitted = { msg ->
                    onSubmitted(msg)
                    onDismiss()
                }
            )
        }
    }
}

@Composable
private fun BugReportFormBody(
    submitted: Boolean,
    onSubmit: suspend (title: String, description: String, steps: String?, attachment: IncomingEvidenceItem?) -> Result<String>,
    onSubmitted: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var attachment by remember { mutableStateOf<IncomingEvidenceItem?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (
                val res = PaymentEvidenceStorage.ingestFromUri(
                    context = context,
                    uri = uri,
                    maxBytes = PaymentEvidenceStorage.MAX_SUPPORT_IMAGE_BYTES,
                    allowedMimes = PaymentEvidenceStorage.SUPPORT_ALLOWED_MIMES
                )
            ) {
                is EvidenceValidationResult.Valid -> {
                    attachment?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
                    attachment = res.item
                    error = null
                }
                is EvidenceValidationResult.Invalid -> {
                    error = res.reason
                }
            }
        }
    }

    FormCardShell(
        icon = Icons.Outlined.BugReport,
        title = "Bug Report",
        subtitle = if (submitted) "Submitted" else "Describe the bug. Optional PNG/JPG/JPEG screenshot under 1 MB."
    ) {
        if (submitted) {
            SubmittedBanner("Bug report received. Thank you for helping improve Hyper eSports.")
        } else {
            HyperTextField(
                value = title,
                onValueChange = { title = it.take(120); error = null },
                label = "Bug Title",
                placeholder = "e.g. Match screen froze on open",
                testTag = "bug_report_title_input"
            )
            HyperTextField(
                value = description,
                onValueChange = { description = it.take(1200); error = null },
                label = "What happened?",
                placeholder = "Describe what went wrong",
                singleLine = false,
                testTag = "bug_report_description_input"
            )
            HyperTextField(
                value = steps,
                onValueChange = { steps = it.take(800) },
                label = "Steps to Reproduce (Optional)",
                placeholder = "1. Open Wallet  2. Tap ...",
                singleLine = false,
                testTag = "bug_report_steps_input"
            )

            AttachmentPickerChip(
                label = "Attach Screenshot (PNG/JPG, < 1 MB)",
                attachment = attachment,
                onPick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onRemove = {
                    attachment?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
                    attachment = null
                }
            )

            error?.let { ErrorInline(it) }

            HyperPrimaryButton(
                text = if (isSubmitting) "Submitting..." else "Submit Bug Report",
                enabled = !isSubmitting,
                onClick = {
                    val t = title.trim()
                    val d = description.trim()
                    if (t.length < 4 || d.length < 8) {
                        error = "Enter a short title (min 4 chars) and description (min 8 chars)."
                        return@HyperPrimaryButton
                    }
                    isSubmitting = true
                    error = null
                    scope.launch {
                        val res = onSubmit(t, d, steps.trim().takeIf { it.isNotEmpty() }, attachment)
                        isSubmitting = false
                        res.onSuccess { msg ->
                            attachment = null
                            onSubmitted(msg)
                        }.onFailure { err ->
                            error = err.message ?: "Unable to submit bug report."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "bug_report_submit_button"
            )
        }
    }
}

/**
 * Route C: Support Assistant Assisted Payment Evidence Review Form.
 *
 * This is the ONLY flow in the entire app that allows Gallery upload for payment proof,
 * and strictly only for eligible EXPIRED payment orders.
 */
@Composable
fun InlinePaymentEvidenceReviewCard(
    eligibleExpiredOrders: List<PaymentOrder>,
    preselectedOrderId: String?,
    submitted: Boolean,
    onSubmit: suspend (
        order: PaymentOrder,
        evidenceItem: IncomingEvidenceItem,
        utr: String?,
        message: String?
    ) -> Result<EvidenceSubmissionResult>,
    onSubmitted: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedOrderId by remember(preselectedOrderId, eligibleExpiredOrders) {
        mutableStateOf(
            preselectedOrderId?.takeIf { id -> eligibleExpiredOrders.any { it.id == id } }
                ?: eligibleExpiredOrders.firstOrNull()?.id
        )
    }
    var attachment by remember { mutableStateOf<IncomingEvidenceItem?>(null) }
    var utr by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    // Zero-permission Photo Picker for Gallery receipt upload (Route C only)
    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (
                val res = PaymentEvidenceStorage.ingestFromUri(
                    context = context,
                    uri = uri,
                    maxBytes = PaymentEvidenceStorage.MAX_PAYMENT_EVIDENCE_BYTES,
                    allowedMimes = PaymentEvidenceStorage.PAYMENT_ALLOWED_MIMES
                )
            ) {
                is EvidenceValidationResult.Valid -> {
                    attachment?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
                    attachment = res.item
                    error = null
                }
                is EvidenceValidationResult.Invalid -> {
                    error = res.reason
                }
            }
        }
    }

    FormCardShell(
        icon = Icons.Filled.Description,
        title = "Payment Evidence Review",
        subtitle = if (submitted) "Support ticket opened" else "For expired sessions where payment succeeded · 24–48 hrs manual review."
    ) {
        when {
            submitted -> SubmittedBanner("Manual investigation support ticket opened. Your payment session remains expired; an admin will verify your receipt before any wallet credit.")
            eligibleExpiredOrders.isEmpty() -> Text(
                text = "You have no expired payment sessions awaiting investigation right now. For active sessions, share your receipt directly from your UPI app before expiry.",
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.supportingText
            )
            else -> {
                Text(
                    text = "SELECT EXPIRED ORDER",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    ),
                    color = HyperTheme.colors.mutedText
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    eligibleExpiredOrders.take(5).forEach { order ->
                        val selected = order.id == selectedOrderId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) HyperTheme.colors.elevatedSurface else HyperTheme.colors.deepSurface)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.subtleDivider,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable(role = Role.RadioButton) { selectedOrderId = order.id }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${order.orderCode} · ₹${String.format(Locale.US, "%.2f", order.amount)}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Payment Session Expired · ${order.createdAtLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                AttachmentPickerChip(
                    label = "Upload Receipt from Gallery (PNG/JPG/WebP, <= 5 MB)",
                    attachment = attachment,
                    onPick = {
                        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onRemove = {
                        attachment?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
                        attachment = null
                    }
                )

                HyperTextField(
                    value = utr,
                    onValueChange = { utr = it.take(64) },
                    label = "UTR / Reference (Optional)",
                    placeholder = "Enter 12-digit UTR if available",
                    testTag = "ai_evidence_utr_input"
                )
                HyperTextField(
                    value = message,
                    onValueChange = { message = it.take(500) },
                    label = "Note (Optional)",
                    placeholder = "Any details for our verification team",
                    singleLine = false,
                    testTag = "ai_evidence_note_input"
                )

                error?.let { ErrorInline(it) }

                HyperPrimaryButton(
                    text = if (isSubmitting) "Submitting..." else "Submit for Manual Review",
                    enabled = !isSubmitting && selectedOrderId != null && attachment != null,
                    onClick = {
                        val order = eligibleExpiredOrders.find { it.id == selectedOrderId } ?: return@HyperPrimaryButton
                        val file = attachment ?: return@HyperPrimaryButton
                        isSubmitting = true
                        error = null
                        scope.launch {
                            val res = onSubmit(
                                order,
                                file,
                                utr.trim().takeIf { it.isNotEmpty() },
                                message.trim().takeIf { it.isNotEmpty() }
                            )
                            isSubmitting = false
                            res.onSuccess { sub ->
                                attachment = null
                                onSubmitted(sub.message)
                            }.onFailure { err ->
                                error = err.message ?: "Unable to submit payment evidence."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "ai_evidence_submit_button"
                )
            }
        }
    }
}

@Composable
private fun FormCardShell(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HyperTheme.colors.elevatedSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = HyperTheme.colors.mutedText
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun AttachmentPickerChip(
    label: String,
    attachment: IncomingEvidenceItem?,
    onPick: () -> Unit,
    onRemove: () -> Unit
) {
    if (attachment == null) {
        HyperSecondaryButton(
            text = label,
            leadingIcon = Icons.Filled.AttachFile,
            height = 44.dp,
            onClick = onPick,
            modifier = Modifier.fillMaxWidth(),
            testTag = "form_attach_image_button"
        )
    } else {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = HyperTheme.colors.deepSurface,
            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (attachment.mimeType.startsWith("image/")) {
                    Image(
                        painter = rememberAsyncImagePainter(model = File(attachment.localPath)),
                        contentDescription = "Selected image preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = attachment.displayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${attachment.mimeType.substringAfter('/').uppercase(Locale.US)} · ${(attachment.sizeBytes / 1024).coerceAtLeast(1)} KB",
                        style = MaterialTheme.typography.labelSmall,
                        color = HyperTheme.colors.mutedText
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Remove attachment",
                        tint = HyperTheme.colors.mutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SubmittedBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = HyperTheme.colors.elevatedSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ErrorInline(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.heightIn(min = 20.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}
