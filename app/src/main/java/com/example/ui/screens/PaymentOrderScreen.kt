package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.example.data.payment.EvidenceSubmissionResult
import com.example.data.payment.IncomingShareDraft
import com.example.data.payment.InstalledUpiApp
import com.example.data.dsu.DsuTimerManager
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.payment.PaymentDisplayState
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.QrCodeGenerator
import com.example.data.payment.UpiAppDetector
import com.example.data.payment.UpiAppSlot
import com.example.data.payment.UpiLaunchResult
import com.example.data.payment.UpiUriBuilder
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.ExtractedReceiptSummaryCard
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.ReceiptFilePreviewCard
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Manual QR + UPI Payment Order Screen.
 *
 * Obsidian Monochrome layout:
 * - Static Header: Back | "Payment Order" | Help (opens Friday Support Assistant)
 * - Prominent locked amount (e.g. ₹100.00), Receiver Name, and copyable Receiver UPI ID
 * - Server-authoritative countdown timer
 * - Crisp square 1:1 dynamic UPI QR code with Download QR Code action
 * - Exact 5 horizontal UPI options: BHIM, Google Pay, PhonePe, Paytm, More
 *   (fire-and-forget ACTION_VIEW; strictly no auto-return, auto-submit, or auto-credit)
 * - Clear manual-verification instructions
 * - Zero-permission Gallery Screenshot Upload using the exact same compression + ML Kit
 *   extraction pipeline as Android Sharesheet
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentOrderScreen(
    order: PaymentOrder?,
    isBusy: Boolean,
    onBack: () -> Unit,
    onOpenHelp: () -> Unit,
    onOrderExpired: (String) -> Unit,
    onRecordUpiSelection: (attemptId: String, packageName: String) -> Unit,
    onRefreshOrder: (String) -> Unit = {},
    onProcessGalleryEvidence: (suspend (PaymentOrder, Uri) -> Result<IncomingShareDraft>)? = null,
    onSubmitGalleryEvidence: (suspend (PaymentOrder, IncomingShareDraft, String?, String?) -> Result<EvidenceSubmissionResult>)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val discovery = remember(context) { UpiAppDetector.discover(context) }
    var showMoreAppsSheet by remember { mutableStateOf(false) }
    var isSavingQr by remember { mutableStateOf(false) }

    var galleryDraft by remember(order?.id) { mutableStateOf<IncomingShareDraft?>(null) }
    var galleryUtrInput by remember(galleryDraft?.extractedUtrHint) {
        mutableStateOf(galleryDraft?.extractedUtrHint.orEmpty())
    }
    var galleryNoteInput by remember(galleryDraft?.receivedAtMs) { mutableStateOf("") }
    var isProcessingGallery by remember { mutableStateOf(false) }
    var isSubmittingGallery by remember { mutableStateOf(false) }

    // Clean up any uncommitted local gallery cache files when leaving the screen.
    DisposableEffect(order?.id) {
        onDispose {
            galleryDraft?.items?.forEach { PaymentEvidenceStorage.cleanupItem(it) }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val currentOrder = order ?: return@rememberLauncherForActivityResult
        if (uri == null || onProcessGalleryEvidence == null) return@rememberLauncherForActivityResult
        if (isProcessingGallery || isSubmittingGallery) return@rememberLauncherForActivityResult
        isProcessingGallery = true
        scope.launch {
            val res = onProcessGalleryEvidence(currentOrder, uri)
            isProcessingGallery = false
            res.onSuccess { newDraft ->
                // Clean up previous draft temp files before replacing
                galleryDraft?.items?.forEach { PaymentEvidenceStorage.cleanupItem(it) }
                galleryDraft = newDraft
                galleryUtrInput = newDraft.extractedUtrHint.orEmpty()
                galleryNoteInput = ""
            }.onFailure { err ->
                snackbarHostState.showSnackbar(
                    err.message ?: "Unable to process selected screenshot."
                )
            }
        }
    }

    var remainingSeconds by remember(order?.id, order?.expiresAtEpochMs) {
        mutableIntStateOf(order?.remainingSeconds() ?: 0)
    }

    // Rehydrate live receiver UPI ID, active attempt code, and authoritative server time after process restart.
    LaunchedEffect(order?.id, order?.status, order?.upiId) {
        val current = order ?: return@LaunchedEffect
        if (current.status.isPayableNow && current.upiId.isNullOrBlank()) {
            onRefreshOrder(current.id)
        }
    }

    // Immediately recompute remaining time & sync server state when returning from background / UPI app.
    DisposableEffect(lifecycleOwner, order?.id, order?.status) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val current = order ?: return@LifecycleEventObserver
                if (current.status.isPayableNow) {
                    val left = current.remainingSeconds()
                    remainingSeconds = left
                    if (left <= 0) {
                        onOrderExpired(current.id)
                    }
                    onRefreshOrder(current.id)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(order?.id, order?.status, order?.expiresAtEpochMs) {
        val current = order ?: return@LaunchedEffect
        if (!current.status.isPayableNow) {
            remainingSeconds = 0
            return@LaunchedEffect
        }
        while (true) {
            val left = current.remainingSeconds()
            remainingSeconds = left
            if (left <= 0) {
                onOrderExpired(current.id)
                break
            }
            delay(1000L)
        }
    }

    val upiUri = remember(order?.id, order?.upiId, order?.activeAttemptCode, order?.amount) {
        val o = order ?: return@remember null
        val upi = o.upiId ?: return@remember null
        val ref = o.activeAttemptCode ?: o.orderCode
        UpiUriBuilder.buildPayUri(
            upiId = upi,
            receiverName = o.receiverName,
            amount = o.amount,
            transactionRef = ref
        )
    }

    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isGeneratingQr by remember { mutableStateOf(false) }
    LaunchedEffect(upiUri) {
        if (upiUri.isNullOrBlank()) {
            qrBitmap = null
            return@LaunchedEffect
        }
        isGeneratingQr = true
        qrBitmap = QrCodeGenerator.generateQrBitmap(upiUri, sizePx = 640)
        isGeneratingQr = false
    }

    val displayState = order?.displayState() ?: PaymentDisplayState.EXPIRED
    val isExpired = order == null || displayState == PaymentDisplayState.EXPIRED
    val isPayable = order != null && displayState == PaymentDisplayState.ACTIVE && remainingSeconds > 0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "Payment Order",
                showBack = true,
                onBackClick = onBack,
                rightContent = {
                    IconButton(
                        onClick = onOpenHelp,
                        modifier = Modifier.testTag("payment_order_help_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "Open Support Assistant",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )

            if (order == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No active payment order found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HyperTheme.colors.mutedText
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 560.dp)
                        .align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Amount + Paying To + Countdown Card
                    item {
                        ChamferedFrameSurface(
                            cutSize = 14.dp,
                            borderColor = HyperTheme.colors.subtleDivider,
                            containerColor = HyperTheme.colors.cardSurface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val dsu = LocalDsuRuntime.current
                                val amountEl = dsu.element("payment_order.amount_display")
                                val receiverNameEl = dsu.element("payment_order.receiver_name")
                                val receiverUpiEl = dsu.element("payment_order.receiver_upi")
                                val timerEl = dsu.element("payment_order.countdown_timer")
                                val timerCfg = dsu.timer(DsuTimerManager.TIMER_PAYMENT_ORDER_EXPIRY)

                                if (amountEl.isVisible) {
                                    Text(
                                        text = "₹${String.format(Locale.US, "%.2f", order.amount)}",
                                        style = MaterialTheme.typography.displaySmall.copy(
                                            fontWeight = FontWeight.Black,
                                            fontFeatureSettings = "tnum",
                                            fontSize = 36.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("payment_order_amount")
                                    )
                                }

                                if (receiverNameEl.isVisible || receiverUpiEl.isVisible) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        if (receiverNameEl.isVisible) {
                                            Text(
                                                text = receiverNameEl.text("label", "PAYING TO"),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 1.4.sp
                                                ),
                                                color = HyperTheme.colors.mutedText
                                            )
                                            Text(
                                                text = order.receiverName,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("payment_order_receiver_name")
                                            )
                                        }
                                        val receiverUpi = order.upiId?.trim().orEmpty()
                                        if (receiverUpiEl.isVisible && !isExpired && receiverUpi.isNotEmpty()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(top = 2.dp)
                                        ) {
                                            Text(
                                                text = receiverUpi,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = HyperTheme.colors.supportingText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .testTag("payment_order_receiver_upi")
                                            )
                                            IconButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(receiverUpi))
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar("Receiver UPI ID copied.")
                                                    }
                                                },
                                                modifier = Modifier.testTag("payment_order_copy_upi_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = "Copy Receiver UPI ID",
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(2.dp))

                                // CRITICAL PAYMENT INVARIANT: hiding the visual countdown NEVER pauses, extends, or disables server expiry.
                                if (timerEl.isVisible && timerCfg.isVisible) {
                                    val formattedClock = DsuTimerManager.formatRemaining(
                                        remainingSeconds = remainingSeconds.toLong(),
                                        format = timerCfg.displayFormat
                                    )
                                    val prefix = timerEl.text("prefix", "Expires in")
                                    val timerText = when (displayState) {
                                        PaymentDisplayState.EXPIRED -> "EXPIRED"
                                        PaymentDisplayState.PENDING -> "PENDING"
                                        PaymentDisplayState.MANUAL_REVIEW -> "MANUAL REVIEW"
                                        PaymentDisplayState.SUCCESS -> "SUCCESS"
                                        PaymentDisplayState.REJECTED -> "REJECTED"
                                        PaymentDisplayState.ACTIVE -> "$prefix $formattedClock"
                                    }
                                    val showTimerWarning = displayState == PaymentDisplayState.ACTIVE &&
                                        timerCfg.warningEnabled &&
                                        remainingSeconds <= timerCfg.warningThresholdSeconds
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isExpired || order.status == PaymentOrderStatus.REJECTED || showTimerWarning) {
                                            MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                        } else {
                                            HyperTheme.colors.elevatedSurface
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (isExpired || order.status == PaymentOrderStatus.REJECTED || showTimerWarning) {
                                                MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                                            } else {
                                                HyperTheme.colors.subtleDivider
                                            }
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Schedule,
                                                contentDescription = null,
                                                tint = if (isExpired || showTimerWarning) MaterialTheme.colorScheme.error
                                                else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = timerText,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = if (isExpired || showTimerWarning) MaterialTheme.colorScheme.error
                                                else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.testTag("payment_order_timer")
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = "Order ${order.orderCode} · Attempt #${order.attemptCount}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                        }
                    }

                    // Dynamic 1:1 Scannable QR Code OR Expired / Status Card
                    item {
                        if (isExpired) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = HyperTheme.colors.cardSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("payment_order_expired_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Schedule,
                                        contentDescription = "Payment Session Expired",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = "Payment Session Expired",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "Each order allows one payment session and cannot be restarted. Session expiry does not mean your UPI payment failed.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.supportingText,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Already paid via UPI but wallet credit is missing? Do not pay again—contact Friday Support Assistant with Order ${order.orderCode} to open a manual investigation ticket.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                    HyperPrimaryButton(
                                        text = "Ask Friday Support Assistant",
                                        leadingIcon = Icons.AutoMirrored.Filled.HelpOutline,
                                        enabled = !isBusy,
                                        onClick = onOpenHelp,
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "payment_order_contact_support_button"
                                    )
                                }
                            }
                        } else if (!isPayable) {
                            val stateIcon = when (displayState) {
                                PaymentDisplayState.SUCCESS -> Icons.Filled.CheckCircle
                                PaymentDisplayState.REJECTED -> Icons.Filled.ErrorOutline
                                PaymentDisplayState.PENDING, PaymentDisplayState.MANUAL_REVIEW -> Icons.Filled.HourglassTop
                                else -> Icons.Filled.Schedule
                            }
                            val stateBody = when (displayState) {
                                PaymentDisplayState.PENDING ->
                                    "Your payment proof has been submitted and is awaiting manual admin verification."
                                PaymentDisplayState.MANUAL_REVIEW ->
                                    "Your payment is under manual review. Wallet credit happens only after authorized admin approval. Estimated SLA: ${order.slaLabel ?: "24–48 hours"}."
                                PaymentDisplayState.SUCCESS ->
                                    "Your wallet has been credited successfully${order.creditedTransactionId?.let { " (Tx ${it.take(10).uppercase(Locale.US)})" }.orEmpty()}."
                                PaymentDisplayState.REJECTED ->
                                    order.rejectionReason?.takeIf { it.isNotBlank() }
                                        ?: "This payment order was rejected. Contact Friday Support Assistant if you need help."
                                else ->
                                    "This payment order cannot accept new payments. Check Transaction Details for current status."
                            }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = HyperTheme.colors.cardSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("payment_order_status_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = stateIcon,
                                        contentDescription = displayState.title,
                                        tint = if (displayState == PaymentDisplayState.REJECTED) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Text(
                                        text = displayState.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (displayState == PaymentDisplayState.REJECTED) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    Text(
                                        text = stateBody,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.supportingText,
                                        textAlign = TextAlign.Center
                                    )
                                    if (displayState == PaymentDisplayState.REJECTED) {
                                        HyperPrimaryButton(
                                            text = "Ask Friday Support Assistant",
                                            leadingIcon = Icons.AutoMirrored.Filled.HelpOutline,
                                            onClick = onOpenHelp,
                                            modifier = Modifier.fillMaxWidth(),
                                            testTag = "payment_order_contact_support_button"
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Crisp 1:1 White Quiet-Zone QR Card
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                    modifier = Modifier
                                        .fillMaxWidth(0.76f)
                                        .widthIn(max = 280.dp)
                                        .aspectRatio(1f)
                                        .testTag("payment_order_qr_card")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when {
                                            qrBitmap != null -> Image(
                                                bitmap = qrBitmap!!.asImageBitmap(),
                                                contentDescription = "UPI Payment QR Code for ₹${order.amountInr}",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            isGeneratingQr -> CircularProgressIndicator(
                                                color = Color.Black,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(32.dp)
                                            )
                                            else -> Text(
                                                text = "QR unavailable",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.DarkGray
                                            )
                                        }
                                    }
                                }

                                HyperSecondaryButton(
                                    text = if (isSavingQr) "Saving QR…" else "Download QR Code",
                                    leadingIcon = Icons.Filled.Download,
                                    enabled = qrBitmap != null && !isSavingQr,
                                    onClick = {
                                        val bmp = qrBitmap ?: return@HyperSecondaryButton
                                        isSavingQr = true
                                        scope.launch {
                                            val saveRes = QrCodeGenerator.saveQrToGallery(
                                                context = context,
                                                bitmap = bmp,
                                                orderCode = order.orderCode
                                            )
                                            isSavingQr = false
                                            saveRes.onSuccess { location ->
                                                snackbarHostState.showSnackbar("QR code saved to $location")
                                            }.onFailure { err ->
                                                snackbarHostState.showSnackbar(
                                                    err.message ?: "Unable to save QR code."
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(0.76f).widthIn(max = 280.dp),
                                    testTag = "payment_order_download_qr_button"
                                )
                            }
                        }
                    }

                    // Exact 5 Horizontal UPI Options: BHIM, Google Pay, PhonePe, Paytm, More
                    if (!isExpired && upiUri != null) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "PAY WITH UPI APP",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.4.sp
                                    ),
                                    color = HyperTheme.colors.mutedText,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("payment_order_upi_row"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    discovery.primaryRow.forEach { slot ->
                                        UpiAppTile(
                                            slot = slot,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                if (slot.isMoreOverflow) {
                                                    showMoreAppsSheet = true
                                                } else if (!slot.isInstalled || slot.packageName == null) {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            "${slot.label} is not installed on this device."
                                                        )
                                                    }
                                                } else if (!order.status.isPayableNow || order.remainingSeconds() <= 0) {
                                                    remainingSeconds = 0
                                                    onOrderExpired(order.id)
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            "Payment Session Expired. This order cannot accept new payments."
                                                        )
                                                    }
                                                } else {
                                                    order.activeAttemptId?.let { aid ->
                                                        onRecordUpiSelection(aid, slot.packageName)
                                                    }
                                                    val launchRes = UpiAppDetector.launchUpiPayDetailed(
                                                        context = context,
                                                        upiUri = upiUri,
                                                        targetPackage = slot.packageName
                                                    )
                                                    val errorMsg = when (launchRes) {
                                                        is UpiLaunchResult.Launched -> null
                                                        UpiLaunchResult.InvalidUri ->
                                                            "Payment link is invalid. Please download or scan the QR code."
                                                        is UpiLaunchResult.AppNotInstalled ->
                                                            "${slot.label} is not installed on this device."
                                                        is UpiLaunchResult.CannotHandleRequest ->
                                                            launchRes.message
                                                        is UpiLaunchResult.LaunchFailed ->
                                                            "Could not open ${slot.label}. ${launchRes.message}"
                                                    }
                                                    if (errorMsg != null) {
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar(errorMsg)
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Gallery Screenshot Upload & Inline Evidence Draft Card (active orders only)
                    if (isPayable && order.status.canSubmitGalleryEvidence && onProcessGalleryEvidence != null && onSubmitGalleryEvidence != null) {
                        item(key = "payment_order_gallery_upload") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = HyperTheme.colors.cardSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("payment_order_evidence_section")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "SUBMIT PAYMENT PROOF",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.2.sp
                                        ),
                                        color = HyperTheme.colors.mutedText
                                    )
                                    val draft = galleryDraft
                                    if (draft == null || draft.primaryFile == null) {
                                        Text(
                                            text = "Already completed the UPI payment? Upload your receipt screenshot from Gallery or share it directly from your UPI app into Hyper eSports.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.supportingText
                                        )
                                        HyperSecondaryButton(
                                            text = if (isProcessingGallery) "Reading Screenshot…" else "Upload Screenshot",
                                            leadingIcon = Icons.Filled.UploadFile,
                                            enabled = !isProcessingGallery && !isBusy,
                                            onClick = {
                                                photoPickerLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            testTag = "payment_order_upload_screenshot_button"
                                        )
                                    } else {
                                        ReceiptFilePreviewCard(item = draft.primaryFile!!)
                                        draft.preliminaryAnalysis?.extracted?.let { extracted ->
                                            ExtractedReceiptSummaryCard(extracted = extracted)
                                        }
                                        HyperTextField(
                                            value = galleryUtrInput,
                                            onValueChange = { galleryUtrInput = it.take(64) },
                                            label = "UTR / Reference (Optional)",
                                            placeholder = "Enter 12-digit UTR if shown on receipt",
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth().testTag("payment_order_utr_input")
                                        )
                                        HyperTextField(
                                            value = galleryNoteInput,
                                            onValueChange = { galleryNoteInput = it.take(500) },
                                            label = "Note (Optional)",
                                            placeholder = "Add details for manual review",
                                            singleLine = false,
                                            modifier = Modifier.fillMaxWidth().testTag("payment_order_note_input")
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            HyperSecondaryButton(
                                                text = "Remove",
                                                enabled = !isSubmittingGallery && !isProcessingGallery,
                                                onClick = {
                                                    draft.items.forEach { PaymentEvidenceStorage.cleanupItem(it) }
                                                    galleryDraft = null
                                                    galleryUtrInput = ""
                                                    galleryNoteInput = ""
                                                },
                                                modifier = Modifier.weight(1f),
                                                testTag = "payment_order_remove_evidence_button"
                                            )
                                            HyperPrimaryButton(
                                                text = if (isSubmittingGallery) "Submitting…" else "Submit for Manual Verification",
                                                enabled = !isSubmittingGallery && !isProcessingGallery && !isBusy,
                                                onClick = {
                                                    isSubmittingGallery = true
                                                    scope.launch {
                                                        val res = onSubmitGalleryEvidence(
                                                            order,
                                                            draft,
                                                            galleryUtrInput.trim().takeIf { it.isNotEmpty() },
                                                            galleryNoteInput.trim().takeIf { it.isNotEmpty() }
                                                        )
                                                        isSubmittingGallery = false
                                                        res.onSuccess {
                                                            draft.items.forEach { PaymentEvidenceStorage.cleanupItem(it) }
                                                            galleryDraft = null
                                                        }.onFailure { err ->
                                                            snackbarHostState.showSnackbar(
                                                                err.message ?: "Unable to submit evidence."
                                                            )
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1.6f),
                                                testTag = "payment_order_submit_evidence_button"
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Manual Payment Verification Instructions
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = HyperTheme.colors.deepSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = HyperTheme.colors.supportingText,
                                    modifier = Modifier.size(18.dp).padding(top = 2.dp)
                                )
                                Text(
                                    text = if (isExpired) {
                                        "Friday cannot approve payments or credit wallets. All missing-credit cases are investigated manually by an authorized admin."
                                    } else {
                                        "1. Pay the exact amount via QR or any UPI app.\n2. Take a screenshot or share the receipt directly to Hyper eSports.\n3. Submit for manual review. Wallet balance is credited only after authorized admin approval."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = HyperTheme.colors.supportingText
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }

    if (showMoreAppsSheet && upiUri != null && order != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMoreAppsSheet = false },
            sheetState = sheetState,
            containerColor = HyperTheme.colors.cardSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "More UPI Apps",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                val list = discovery.otherInstalledApps
                if (list.isEmpty()) {
                    Text(
                        text = "No additional UPI apps detected on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                    HyperPrimaryButton(
                        text = "Open System UPI Chooser",
                        onClick = {
                            showMoreAppsSheet = false
                            if (!order.status.isPayableNow || order.remainingSeconds() <= 0) {
                                remainingSeconds = 0
                                onOrderExpired(order.id)
                                scope.launch {
                                    snackbarHostState.showSnackbar("This payment window has expired.")
                                }
                            } else {
                                val launchRes = UpiAppDetector.launchUpiPayDetailed(context, upiUri, null)
                                if (launchRes !is UpiLaunchResult.Launched) {
                                    val msg = when (launchRes) {
                                        UpiLaunchResult.InvalidUri -> "Payment link is invalid."
                                        is UpiLaunchResult.AppNotInstalled -> "Selected app is not installed."
                                        is UpiLaunchResult.CannotHandleRequest -> launchRes.message
                                        is UpiLaunchResult.LaunchFailed -> launchRes.message
                                        else -> "Unable to open UPI chooser."
                                    }
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "upi_more_system_chooser"
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(list, key = { it.packageName }) { app ->
                            MoreUpiAppRow(
                                app = app,
                                onClick = {
                                    showMoreAppsSheet = false
                                    if (!order.status.isPayableNow || order.remainingSeconds() <= 0) {
                                        remainingSeconds = 0
                                        onOrderExpired(order.id)
                                        scope.launch {
                                            snackbarHostState.showSnackbar("This payment window has expired.")
                                        }
                                        return@MoreUpiAppRow
                                    }
                                    order.activeAttemptId?.let { aid ->
                                        onRecordUpiSelection(aid, app.packageName)
                                    }
                                    val launchRes = UpiAppDetector.launchUpiPayDetailed(context, upiUri, app.packageName)
                                    if (launchRes !is UpiLaunchResult.Launched) {
                                        val msg = when (launchRes) {
                                            UpiLaunchResult.InvalidUri -> "Payment link is invalid."
                                            is UpiLaunchResult.AppNotInstalled -> "${app.label} is not installed."
                                            is UpiLaunchResult.CannotHandleRequest -> launchRes.message
                                            is UpiLaunchResult.LaunchFailed -> "Unable to launch ${app.label}."
                                            else -> "Unable to launch ${app.label}."
                                        }
                                        scope.launch {
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpiAppTile(
    slot: UpiAppSlot,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val iconBitmap = remember(slot.icon) {
        runCatching { slot.icon?.toBitmap(width = 128, height = 128)?.asImageBitmap() }.getOrNull()
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp)
            .testTag("upi_option_${slot.key}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    if (slot.isMoreOverflow) HyperTheme.colors.elevatedSurface
                    else if (iconBitmap != null) Color.White
                    else HyperTheme.colors.deepSurface
                )
                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            when {
                slot.isMoreOverflow -> Icon(
                    imageVector = Icons.Filled.MoreHoriz,
                    contentDescription = "More UPI apps",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
                iconBitmap != null -> Image(
                    bitmap = iconBitmap,
                    contentDescription = "${slot.label} official app icon",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
                else -> Icon(
                    imageVector = Icons.Filled.AccountBalance,
                    contentDescription = "${slot.label} not installed",
                    tint = HyperTheme.colors.mutedText.copy(alpha = 0.55f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Text(
            text = slot.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = if (slot.isInstalled || slot.isMoreOverflow) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (slot.isInstalled || slot.isMoreOverflow) {
                MaterialTheme.colorScheme.onSurface
            } else {
                HyperTheme.colors.mutedText.copy(alpha = 0.65f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun MoreUpiAppRow(
    app: InstalledUpiApp,
    onClick: () -> Unit
) {
    val bmp = remember(app.icon) {
        runCatching { app.icon?.toBitmap(width = 96, height = 96)?.asImageBitmap() }.getOrNull()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(HyperTheme.colors.deepSurface)
            .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = app.label,
                    modifier = Modifier.size(32.dp).clip(CircleShape)
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.AccountBalance,
                    contentDescription = null,
                    tint = Color.DarkGray,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Text(
            text = app.label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
