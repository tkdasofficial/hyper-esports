package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.UpiAppDetector
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * H-SPVRS Transaction Details screen with strict status-based actions:
 * - Successful / Credited: verification details & timestamps (no resubmission).
 * - Expired: `Restart Payment` (same Order ID, fresh 2-min attempt) AND
 *   `Submit Payment Evidence` (NO Gallery picker — launches installed UPI app so user
 *   shares the receipt back via Android Sharesheet; notes Support Assistant fallback).
 * - Manual Review Pending / Under Review: submission timestamp & SLA (duplicate blocked).
 * - Rejected: admin rejection reason & `Contact Support Assistant` (NO restart/resubmit).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailsScreen(
    order: PaymentOrder?,
    isBusy: Boolean,
    onBack: () -> Unit,
    onRefreshOrder: (String) -> Unit,
    onOpenActivePaymentOrder: (PaymentOrder) -> Unit,
    onRestartOrder: suspend (String) -> Result<PaymentOrder>,
    onOpenSupportAssistant: (String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showUpiShareGuideSheet by remember { mutableStateOf(false) }

    val discovery = remember(context) { UpiAppDetector.discover(context) }

    LaunchedEffect(order?.id) {
        order?.id?.let(onRefreshOrder)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(
            title = "Transaction Details",
            showBack = true,
            onBackClick = onBack
        )

        if (order == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Order details could not be loaded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.mutedText
                )
            }
        } else {
            androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .align(Alignment.TopCenter),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Hero Status Card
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
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val icon = when {
                                        order.status.isFinalSuccess -> Icons.Filled.CheckCircle
                                        order.status == PaymentOrderStatus.REJECTED -> Icons.Filled.ErrorOutline
                                        order.status.isInReview -> Icons.Filled.HourglassTop
                                        order.status == PaymentOrderStatus.EXPIRED -> Icons.Filled.Schedule
                                        else -> Icons.Filled.ReceiptLong
                                    }
                                    val tint = when {
                                        order.status == PaymentOrderStatus.REJECTED -> MaterialTheme.colorScheme.error
                                        order.status.isFinalSuccess -> MaterialTheme.colorScheme.onSurface
                                        else -> HyperTheme.colors.supportingText
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = order.status.displayLabel,
                                        tint = tint,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "₹${String.format(Locale.US, "%.2f", order.amount)}",
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontWeight = FontWeight.Black,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = order.status.displayLabel,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = tint,
                                            modifier = Modifier.testTag("tx_details_status_label")
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = HyperTheme.colors.elevatedSurface,
                                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                                    ) {
                                        Text(
                                            text = order.orderCode,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }

                                if (order.status == PaymentOrderStatus.REJECTED && !order.rejectionReason.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "REJECTION REASON",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 1.sp
                                                ),
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            Text(
                                                text = order.rejectionReason,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.testTag("tx_details_rejection_reason")
                                            )
                                        }
                                    }
                                }

                                if (order.status.isInReview) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = HyperTheme.colors.deepSurface,
                                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Your evidence is queued for manual verification. Estimated SLA: ${order.slaLabel ?: "24–48 hours"}. Duplicate submissions are blocked.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.supportingText,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                if (order.walletRestricted) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Some wallet actions are temporarily paused during verification review. Contact Support Assistant for help.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Status-Specific Action Buttons
                    item {
                        when {
                            order.status.isPayableNow -> {
                                HyperPrimaryButton(
                                    text = "Resume Payment Order",
                                    leadingIcon = Icons.Filled.Schedule,
                                    onClick = { onOpenActivePaymentOrder(order) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "tx_details_resume_button"
                                )
                            }
                            order.status == PaymentOrderStatus.EXPIRED -> {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    HyperPrimaryButton(
                                        text = if (isBusy) "Restarting..." else "Restart Payment",
                                        leadingIcon = Icons.Filled.Refresh,
                                        enabled = !isBusy,
                                        onClick = {
                                            scope.launch {
                                                val res = onRestartOrder(order.id)
                                                res.onSuccess { restarted ->
                                                    onOpenActivePaymentOrder(restarted)
                                                }.onFailure {
                                                    snackbarHostState.showSnackbar(
                                                        it.message ?: "Unable to restart payment order."
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "tx_details_restart_button"
                                    )
                                    // Route B2: NO Gallery picker here! Opens UPI app share flow only.
                                    HyperSecondaryButton(
                                        text = "Submit Payment Evidence",
                                        leadingIcon = Icons.Filled.Share,
                                        onClick = { showUpiShareGuideSheet = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "tx_details_submit_evidence_button"
                                    )
                                }
                            }
                            order.status == PaymentOrderStatus.REJECTED -> {
                                // Strictly NO restart or resubmission for rejected orders
                                HyperPrimaryButton(
                                    text = "Contact Support Assistant",
                                    leadingIcon = Icons.AutoMirrored.Filled.HelpOutline,
                                    onClick = { onOpenSupportAssistant(order.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "tx_details_contact_support_button"
                                )
                            }
                            else -> Unit
                        }
                    }

                    // Order Metadata
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HyperSectionLabel(title = "Order Summary")
                            HyperGroupedCard {
                                DetailKvRow("Order ID", order.orderCode)
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                DetailKvRow("Paying To", order.receiverName.ifBlank { "—" })
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                DetailKvRow("Attempts", "${order.attemptCount}")
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                DetailKvRow("Created", order.createdAtLabel)
                                if (!order.verifiedAt.isNullOrBlank()) {
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                    DetailKvRow("Verified At", order.verifiedAt)
                                }
                                if (!order.slaLabel.isNullOrBlank()) {
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                    DetailKvRow("Estimated SLA", order.slaLabel)
                                }
                                if (!order.creditedTransactionId.isNullOrBlank()) {
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                    DetailKvRow("Ledger Tx", order.creditedTransactionId.take(12).uppercase())
                                }
                                order.reconciliationStatus?.let { recon ->
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                    DetailKvRow("Reconciliation", recon.userLabel)
                                }
                                order.latestTimestampStatus?.let { ts ->
                                    val tsState = com.example.data.payment.hspvrs.TimestampVerificationState.fromWire(ts)
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                    DetailKvRow("Time Check", tsState.userLabel)
                                }
                            }
                        }
                    }

                    // Attempt History
                    if (order.attempts.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HyperSectionLabel(title = "Attempt History")
                                HyperGroupedCard {
                                    order.attempts.forEachIndexed { idx, att ->
                                        if (idx > 0) {
                                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column {
                                                Text(
                                                    text = "Attempt #${att.attemptNumber} · ${att.attemptCode}",
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = att.startedAt,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = HyperTheme.colors.mutedText
                                                )
                                            }
                                            Text(
                                                text = att.status.replace('_', ' ').uppercase(Locale.US),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = HyperTheme.colors.supportingText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Submitted Evidence History
                    if (order.evidence.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HyperSectionLabel(title = "Submitted Evidence")
                                HyperGroupedCard {
                                    order.evidence.forEachIndexed { idx, ev ->
                                        if (idx > 0) {
                                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = ev.route.label,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (!ev.userUtr.isNullOrBlank()) {
                                                Text(
                                                    text = "UTR: ${ev.userUtr}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = HyperTheme.colors.supportingText
                                                )
                                            }
                                            if (!ev.userMessage.isNullOrBlank()) {
                                                Text(
                                                    text = ev.userMessage,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = HyperTheme.colors.mutedText,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = ev.createdAt,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = HyperTheme.colors.mutedText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                )
            }
        }
    }

    // Expired order "Submit Payment Evidence" sheet: STRICTLY NO gallery upload!
    if (showUpiShareGuideSheet && order != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showUpiShareGuideSheet = false },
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
                Text(
                    text = "Share Receipt from UPI App",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Open the UPI app you paid with, locate the transaction for ₹${String.format(Locale.US, "%.2f", order.amount)}, and tap Share → Hyper eSports.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.supportingText
                )

                if (discovery.allInstalledApps.isEmpty()) {
                    Text(
                        text = "No installed UPI apps detected on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(discovery.allInstalledApps, key = { it.packageName }) { app ->
                            MoreUpiAppRow(
                                app = app,
                                onClick = {
                                    showUpiShareGuideSheet = false
                                    val ok = UpiAppDetector.launchAppHome(context, app.packageName)
                                    if (!ok) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Could not open ${app.label}.")
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HyperTheme.colors.deepSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "App doesn't support sharing receipts? Ask our Support Assistant to submit your receipt for manual review (24–48 hrs).",
                            style = MaterialTheme.typography.labelSmall,
                            color = HyperTheme.colors.supportingText
                        )
                        HyperSecondaryButton(
                            text = "Open Support Assistant",
                            leadingIcon = Icons.AutoMirrored.Filled.HelpOutline,
                            onClick = {
                                showUpiShareGuideSheet = false
                                onOpenSupportAssistant(order.id)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "expired_evidence_open_support_button"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailKvRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
