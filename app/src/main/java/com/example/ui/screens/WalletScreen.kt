package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsEsports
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.payment.hspvrs.UsageAccessHelper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.DsuFilterCatalog
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.payment.PaymentEntryConfig
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.validation.Validators
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperTextField
import com.example.ui.components.TransactionListSkeleton
import com.example.ui.components.formatInr
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Wallet screen integrated with H-SPVRS:
 * - Beveled chamfered Balance Card (TOTAL BALANCE, ADD FUNDS / WITHDRAW side-by-side,
 *   recessed 2-col bottom strip DEPOSIT / WINNINGS)
 * - Add Funds opens H-SPVRS Amount Carousel Sheet -> creates backend order -> PaymentOrderScreen
 * - Payment Orders ledger showing Active / Expired / Review / Rejected / Credited orders
 * - Compact filter chip row + grouped flat Transaction History ledger
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    state: HyperUiState,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onCreatePaymentOrder: suspend (Int) -> Result<PaymentOrder>,
    onPaymentOrderReady: (PaymentOrder) -> Unit,
    onOpenOrderDetails: (String) -> Unit,
    onRequestWithdrawal: suspend (Int, String) -> Result<String>,
    onSelectTransactionFilter: (TransactionType?) -> Unit
) {
    val scope = rememberCoroutineScope()
    val dsu = LocalDsuRuntime.current
    val walletTitle = dsu.text("wallet.title", "text", "Wallet")
    val walletBannerEl = dsu.element("wallet.maintenance_banner")
    val balanceTotalEl = dsu.element("wallet.balance_total")
    val addFundsEl = dsu.element("wallet.add_funds_button")
    val withdrawEl = dsu.element("wallet.withdraw_button")
    val depositBalanceEl = dsu.element("wallet.deposit_balance")
    val winningBalanceEl = dsu.element("wallet.winning_balance")
    val depositsPaused = dsu.emergency("suspend_deposits") != null
    val withdrawalsPaused = dsu.emergency("suspend_withdrawals") != null
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddSheet by remember { mutableStateOf(false) }
    var showWithdrawSheet by remember { mutableStateOf(false) }
    var showUsageAccessDialog by remember { mutableStateOf(false) }
    var usageAccessGranted by remember { mutableStateOf(UsageAccessHelper.isUsageAccessGranted(context)) }
    var pendingWithdrawal by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageAccessGranted = UsageAccessHelper.isUsageAccessGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val filteredTransactions = remember(state.transactions, state.selectedTransactionFilter) {
        if (state.selectedTransactionFilter == null) state.transactions
        else state.transactions.filter { it.type == state.selectedTransactionFilter }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperPrimaryTopBar(
                title = walletTitle,
                unreadNotificationsCount = state.unreadNotificationsCount,
                onProfileClick = onOpenProfile,
                onNotificationsClick = onOpenNotifications,
                showSearch = false
            )

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 900.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (walletBannerEl.isVisible && !walletBannerEl.messageText.isNullOrBlank()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text(
                                        text = walletBannerEl.text("title", "Wallet Notice"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = walletBannerEl.messageText.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // Beveled Chamfered Balance Card
                    item {
                        ChamferedFrameSurface(
                            cutSize = 14.dp,
                            borderColor = HyperTheme.colors.subtleDivider,
                            containerColor = HyperTheme.colors.cardSurface,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (balanceTotalEl.isVisible) {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = balanceTotalEl.text("label", "TOTAL BALANCE"),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 1.4.sp
                                                ),
                                                color = HyperTheme.colors.mutedText
                                            )
                                            Text(
                                                text = formatInr(state.wallet.totalBalance),
                                                style = MaterialTheme.typography.displaySmall.copy(
                                                    fontWeight = FontWeight.Black,
                                                    fontFeatureSettings = "tnum",
                                                    fontSize = 32.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (addFundsEl.isVisible) {
                                            HyperPrimaryButton(
                                                text = addFundsEl.text("label", "Add Funds"),
                                                leadingIcon = Icons.Filled.Add,
                                                height = 42.dp,
                                                enabled = addFundsEl.isEnabled && !depositsPaused && !state.walletRestriction.isRestricted,
                                                onClick = {
                                                    usageAccessGranted = UsageAccessHelper.isUsageAccessGranted(context)
                                                    if (usageAccessGranted) {
                                                        showAddSheet = true
                                                    } else {
                                                        showUsageAccessDialog = true
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                testTag = "wallet_add_money_button"
                                            )
                                        }
                                        if (withdrawEl.isVisible) {
                                            HyperSecondaryButton(
                                                text = if (state.isWithdrawalBusy) "Submitting..." else withdrawEl.text("label", "Withdraw"),
                                                leadingIcon = Icons.Filled.ArrowUpward,
                                                height = 42.dp,
                                                enabled = withdrawEl.isEnabled && !withdrawalsPaused && !state.isWithdrawalBusy && !state.walletRestriction.isRestricted,
                                                onClick = { showWithdrawSheet = true },
                                                modifier = Modifier.weight(1f),
                                                testTag = "wallet_withdraw_button"
                                            )
                                        }
                                    }
                                }

                                if (depositBalanceEl.isVisible || winningBalanceEl.isVisible) {
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min)
                                            .background(HyperTheme.colors.deepSurface.copy(alpha = 0.85f))
                                    ) {
                                        if (depositBalanceEl.isVisible) {
                                            SubBalanceCell(
                                                label = depositBalanceEl.text("label", "DEPOSIT"),
                                                value = formatInr(state.wallet.depositBalance),
                                                accentWhite = false,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (depositBalanceEl.isVisible && winningBalanceEl.isVisible) {
                                            Box(
                                                modifier = Modifier
                                                    .width(1.dp)
                                                    .fillMaxHeight()
                                                    .background(HyperTheme.colors.subtleDivider)
                                            )
                                        }
                                        if (winningBalanceEl.isVisible) {
                                            SubBalanceCell(
                                                label = winningBalanceEl.text("label", "WINNINGS"),
                                                value = formatInr(state.wallet.winningBalance),
                                                accentWhite = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.walletRestriction.isRestricted || state.walletRestriction.recoveryPendingCount > 0) {
                        item(key = "wallet_restriction_notice") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (state.walletRestriction.isRestricted) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                                } else {
                                    HyperTheme.colors.cardSurface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (state.walletRestriction.isRestricted) {
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                                    } else {
                                        HyperTheme.colors.subtleDivider
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .testTag("wallet_restriction_notice_card")
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (state.walletRestriction.isRestricted) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (state.walletRestriction.isRestricted) {
                                                "Wallet Temporarily Restricted"
                                            } else {
                                                "Payment Review in Progress"
                                            },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = state.walletRestriction.restrictionReason
                                                ?: "A past payment is currently under review. Contact Support Assistant if you have questions.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.supportingText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "wallet_feedback") {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = feedbackMessage != null,
                            enter = expandVertically(tween(HyperMotion.EXPAND_DURATION_MS, easing = HyperMotion.EaseOutExpo)) + fadeIn(tween(150)),
                            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = HyperTheme.colors.elevatedSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = feedbackMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.supportingText,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    // H-SPVRS Payment Orders Section
                    if (state.paymentOrders.isNotEmpty()) {
                        item(key = "wallet_payment_orders") {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HyperSectionLabel(
                                    title = "Payment Orders",
                                    meta = "${state.paymentOrders.size} ${if (state.paymentOrders.size == 1) "order" else "orders"}"
                                )
                                HyperGroupedCard {
                                    state.paymentOrders.take(12).forEachIndexed { index, order ->
                                        PaymentOrderRow(
                                            order = order,
                                            onClick = { onOpenOrderDetails(order.id) }
                                        )
                                        if (index < state.paymentOrders.take(12).lastIndex) {
                                            HorizontalDivider(
                                                thickness = 1.dp,
                                                color = HyperTheme.colors.elevatedSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Filter Chips (backend-driven via ui_filter_groups / ui_filter_options)
                    val txFilterGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_WALLET_TRANSACTIONS)
                    val txFilterOptions = txFilterGroup.visibleOptions(dsu.context.appVersionCode)
                    if (txFilterGroup.isVisible && txFilterOptions.isNotEmpty() && dsu.isVisible("wallet.transaction_filters")) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                txFilterOptions.forEach { opt ->
                                    val txType = if (opt.rule.all) null else opt.rule.toTransactionTypeOrNull()
                                    if (opt.rule.all || txType != null) {
                                        HyperCapsuleChip(
                                            label = opt.displayLabel(dsu.context.localeCode),
                                            selected = state.selectedTransactionFilter == txType,
                                            onClick = {
                                                if (txFilterGroup.isEnabled && opt.isEnabled && dsu.isEnabled("wallet.transaction_filters")) {
                                                    onSelectTransactionFilter(txType)
                                                }
                                            },
                                            testTag = "wallet_filter_${opt.optionId.lowercase()}"
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Grouped Transaction History Ledger
                    item {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .animateContentSize(tween(HyperMotion.CONTENT_SWAP_MS, easing = HyperMotion.EaseOutExpo)),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HyperSectionLabel(
                                title = "Transaction History",
                                meta = "${filteredTransactions.size} ${if (filteredTransactions.size == 1) "entry" else "entries"}"
                            )

                            val ledgerMode = when {
                                filteredTransactions.isEmpty() && (!state.isCoreLoaded || state.isWalletLoading) -> "skeleton"
                                filteredTransactions.isEmpty() -> "empty_${state.selectedTransactionFilter?.name ?: "all"}"
                                else -> "list_${state.selectedTransactionFilter?.name ?: "all"}"
                            }
                            AnimatedContent(
                                targetState = ledgerMode,
                                transitionSpec = {
                                    fadeIn(tween(HyperMotion.CONTENT_SWAP_MS, easing = HyperMotion.EaseOutExpo)) togetherWith
                                        fadeOut(tween(140))
                                },
                                label = "wallet_ledger_swap"
                            ) { mode ->
                                when {
                                    mode == "skeleton" -> TransactionListSkeleton()
                                    mode.startsWith("empty_") -> {
                                        HyperEmptyState(
                                            icon = Icons.Filled.ReceiptLong,
                                            title = "No Transactions",
                                            description = if (state.selectedTransactionFilter == null) {
                                                "Your deposits, tournament entries, withdrawals, and prizes will show here."
                                            } else {
                                                "No transactions match the selected filter."
                                            }
                                        )
                                    }
                                    else -> {
                                        HyperGroupedCard {
                                            filteredTransactions.forEachIndexed { index, tx ->
                                                LedgerTransactionRow(
                                                    transaction = tx,
                                                    onCopyRef = { ref ->
                                                        scope.launch {
                                                            snackbarHostState.currentSnackbarData?.dismiss()
                                                            snackbarHostState.showSnackbar("Ref copied: $ref")
                                                        }
                                                    }
                                                )
                                                if (index < filteredTransactions.lastIndex) {
                                                    HorizontalDivider(
                                                        thickness = 1.dp,
                                                        color = HyperTheme.colors.elevatedSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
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
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }

    if (showUsageAccessDialog) {
        HyperConfirmDialog(
            title = "Payment Verification Check",
            message = "Allow optional Usage Access in Settings to help confirm which UPI app shares your payment receipt. Hyper eSports never reads screen contents or tracks unrelated apps. Without this permission, receipts take longer to review manually.",
            confirmText = "Open Settings",
            dismissText = "Continue",
            onConfirm = {
                showUsageAccessDialog = false
                UsageAccessHelper.openUsageAccessSettings(context)
            },
            onDismiss = {
                showUsageAccessDialog = false
                showAddSheet = true
            }
        )
    }

    if (showAddSheet) {
        AddFundsCarouselSheet(
            config = state.paymentEntryConfig,
            isBusy = state.isPaymentBusy,
            onDismiss = { showAddSheet = false },
            onContinue = { amount ->
                scope.launch {
                    val result = onCreatePaymentOrder(amount)
                    result.onSuccess { order ->
                        showAddSheet = false
                        onPaymentOrderReady(order)
                    }.onFailure { err ->
                        showAddSheet = false
                        feedbackMessage = err.message ?: "Unable to create payment order."
                    }
                }
            }
        )
    }

    if (showWithdrawSheet) {
        WalletWithdrawalSheet(
            helper = "Eligible Winning Balance: ${formatInr(state.wallet.winningBalance)}. Submitted requests are held as Pending until reviewed and paid out.",
            minAmount = 50,
            maxAmount = minOf(state.wallet.winningBalance, 50_000),
            isBusy = state.isWithdrawalBusy,
            onDismiss = { if (!state.isWithdrawalBusy) showWithdrawSheet = false },
            onConfirm = { amount, payoutNote ->
                if (state.isWithdrawalBusy) return@WalletWithdrawalSheet
                showWithdrawSheet = false
                if (state.securityPrefs.confirmWithdrawals) {
                    pendingWithdrawal = amount to payoutNote
                } else {
                    scope.launch {
                        val result = onRequestWithdrawal(amount, payoutNote)
                        feedbackMessage = result.fold(
                            onSuccess = { it },
                            onFailure = { it.message ?: "Unable to submit withdrawal request." }
                        )
                    }
                }
            }
        )
    }

    pendingWithdrawal?.let { (amount, payoutNote) ->
        HyperConfirmDialog(
            title = "Confirm Withdrawal Request",
            message = "Submit a withdrawal request for ${formatInr(amount)} to \"$payoutNote\"? Funds stay Pending until reviewed and paid out.",
            confirmText = "Submit Request",
            onConfirm = {
                if (state.isWithdrawalBusy) return@HyperConfirmDialog
                pendingWithdrawal = null
                scope.launch {
                    val result = onRequestWithdrawal(amount, payoutNote)
                    feedbackMessage = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Unable to submit withdrawal request." }
                    )
                }
            },
            onDismiss = { pendingWithdrawal = null }
        )
    }
}

@Composable
private fun PaymentOrderRow(
    order: PaymentOrder,
    onClick: () -> Unit
) {
    val displayState = order.displayState()
    val icon = when (displayState) {
        com.example.data.payment.PaymentDisplayState.SUCCESS -> Icons.Filled.CheckCircle
        com.example.data.payment.PaymentDisplayState.REJECTED -> Icons.Filled.ErrorOutline
        com.example.data.payment.PaymentDisplayState.PENDING,
        com.example.data.payment.PaymentDisplayState.MANUAL_REVIEW -> Icons.Filled.HourglassTop
        com.example.data.payment.PaymentDisplayState.EXPIRED -> Icons.Filled.Schedule
        com.example.data.payment.PaymentDisplayState.ACTIVE -> Icons.Filled.QrCode2
    }
    val statusTint = when (displayState) {
        com.example.data.payment.PaymentDisplayState.REJECTED,
        com.example.data.payment.PaymentDisplayState.EXPIRED -> MaterialTheme.colorScheme.error
        com.example.data.payment.PaymentDisplayState.SUCCESS,
        com.example.data.payment.PaymentDisplayState.ACTIVE -> MaterialTheme.colorScheme.onSurface
        else -> HyperTheme.colors.supportingText
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("payment_order_row_${order.orderCode}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(HyperTheme.colors.deepSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = displayState.title,
                tint = statusTint,
                modifier = Modifier.size(17.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = order.orderCode,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    if (order.receiverName.isNotBlank()) {
                        append(order.receiverName)
                        append(" · ")
                    }
                    append(order.createdAtLabel)
                },
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = HyperTheme.colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "₹${String.format(Locale.US, "%.2f", order.amount)}",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    fontFeatureSettings = "tnum",
                    fontSize = 13.5.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = displayState.title.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                ),
                color = statusTint,
                maxLines = 1
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open order details",
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(16.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddFundsCarouselSheet(
    config: PaymentEntryConfig,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onContinue: (Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var amountText by remember(config.presetAmounts) {
        mutableStateOf(config.presetAmounts.firstOrNull { it >= config.minAmount }?.toString().orEmpty())
    }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = { if (!isBusy) onDismiss() },
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "ADD FUNDS",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Choose an amount to create a payment order with one session and one attempt. Sessions cannot be restarted. Wallet balance is credited only after manual admin approval.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.mutedText
                )
            }

            if (!config.isConfigured) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Deposits are temporarily unavailable while payment receiving details are being configured by the administrator.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Preset Amount Horizontal Carousel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("add_funds_amount_carousel"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                config.presetAmounts.forEach { preset ->
                    val selected = amountText == preset.toString()
                    Surface(
                        onClick = {
                            amountText = preset.toString()
                            error = null
                        },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("add_funds_preset_$preset")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "₹$preset",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HyperTextField(
                value = amountText,
                onValueChange = {
                    amountText = it.filter { ch -> ch.isDigit() }.take(6)
                    error = null
                },
                label = "Custom Amount (₹)",
                placeholder = "Min ₹${config.minAmount} · Max ₹${config.maxAmount}",
                leadingIcon = Icons.Filled.AccountBalanceWallet,
                error = error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                testTag = "wallet_amount_input"
            )

            HyperPrimaryButton(
                text = if (isBusy) "Creating Order..." else "Continue",
                enabled = config.isConfigured && !isBusy,
                onClick = {
                    val parsed = amountText.trim().toIntOrNull()
                    val err = when {
                        parsed == null -> "Enter a valid amount."
                        parsed < config.minAmount -> "Minimum deposit is ₹${config.minAmount}."
                        parsed > config.maxAmount -> "Maximum deposit is ₹${config.maxAmount}."
                        else -> null
                    }
                    error = err
                    if (err == null && parsed != null) {
                        onContinue(parsed)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "wallet_confirm_amount_button"
            )
        }
    }
}

@Composable
private fun SubBalanceCell(
    label: String,
    value: String,
    accentWhite: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            ),
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Black,
                fontFeatureSettings = "tnum",
                fontSize = 18.sp
            ),
            color = if (accentWhite) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText
        )
    }
}

@Composable
private fun LedgerTransactionRow(
    transaction: Transaction,
    onCopyRef: (String) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val icon = when (transaction.type) {
        TransactionType.DEPOSIT -> Icons.Filled.Add
        TransactionType.WITHDRAWAL -> Icons.Filled.ArrowUpward
        TransactionType.ENTRY_FEE -> Icons.Filled.SportsEsports
        TransactionType.WINNINGS -> Icons.Filled.ArrowDownward
        TransactionType.REFUND -> Icons.Filled.Replay
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(HyperTheme.colors.deepSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = transaction.type.label,
                tint = if (transaction.isCredit) MaterialTheme.colorScheme.onSurface
                else HyperTheme.colors.supportingText,
                modifier = Modifier.size(16.dp)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = transaction.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = transaction.timestamp,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = HyperTheme.colors.mutedText,
                    maxLines = 1
                )
                if (transaction.referenceId.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                clipboard.setText(AnnotatedString(transaction.referenceId))
                                onCopyRef(transaction.referenceId)
                            }
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = transaction.referenceId.take(12),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = HyperTheme.colors.supportingText,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy reference",
                            tint = HyperTheme.colors.mutedText,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "${if (transaction.isCredit) "+" else "-"}${formatInr(transaction.amount)}",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    fontFeatureSettings = "tnum",
                    fontSize = 13.5.sp
                ),
                color = if (transaction.isCredit) MaterialTheme.colorScheme.onSurface
                else HyperTheme.colors.supportingText,
                maxLines = 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(
                            when (transaction.status) {
                                TransactionStatus.SUCCESS -> MaterialTheme.colorScheme.onSurface
                                TransactionStatus.PENDING -> HyperTheme.colors.supportingText
                                TransactionStatus.FAILED -> HyperTheme.colors.mutedText
                            }
                        )
                )
                Text(
                    text = transaction.status.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    ),
                    color = when (transaction.status) {
                        TransactionStatus.SUCCESS -> MaterialTheme.colorScheme.onSurface
                        TransactionStatus.PENDING -> HyperTheme.colors.supportingText
                        TransactionStatus.FAILED -> HyperTheme.colors.mutedText
                    },
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletWithdrawalSheet(
    helper: String,
    minAmount: Int,
    maxAmount: Int?,
    isBusy: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (Int, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var amountText by remember { mutableStateOf("") }
    var referenceText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var refError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperTheme.colors.cardSurface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "REQUEST WITHDRAWAL",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(helper, style = MaterialTheme.typography.bodySmall, color = HyperTheme.colors.mutedText)
            HyperTextField(
                value = amountText,
                onValueChange = {
                    amountText = it.filter { ch -> ch.isDigit() }.take(6)
                    error = null
                },
                label = "Amount (₹)",
                placeholder = "e.g. 200",
                leadingIcon = Icons.Filled.AccountBalanceWallet,
                error = error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                testTag = "wallet_withdraw_amount_input"
            )
            HyperTextField(
                value = referenceText,
                onValueChange = {
                    referenceText = it.take(64)
                    refError = null
                },
                label = "UPI ID or Payout Reference",
                placeholder = "e.g. player@upi",
                leadingIcon = Icons.Filled.ReceiptLong,
                error = refError,
                testTag = "wallet_reference_input"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(100, 250, 500).forEach { preset ->
                    HyperSecondaryButton(
                        text = "₹$preset",
                        onClick = {
                            amountText = preset.toString()
                            error = null
                        },
                        height = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            HyperPrimaryButton(
                text = if (isBusy) "Submitting..." else "Submit Withdrawal Request",
                enabled = !isBusy,
                onClick = {
                    val err = Validators.validateAmount(
                        amountText,
                        maxBalance = maxAmount,
                        minAmount = minAmount
                    )
                    val cleanRef = referenceText.trim()
                    val rErr = if (cleanRef.length < 5) {
                        "Enter a valid payout reference (min 5 characters)."
                    } else null
                    error = err
                    refError = rErr
                    if (err == null && rErr == null) {
                        onConfirm(amountText.toInt(), cleanRef)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "wallet_confirm_withdraw_button"
            )
        }
    }
}
