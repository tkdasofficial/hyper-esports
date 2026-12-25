package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.validation.Validators
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperPrimaryTopBar
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.SectionHeader
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.DarkGraphite
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.theme.ObsidianBlack
import com.example.ui.viewmodel.HyperUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    state: HyperUiState,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onRequestDeposit: suspend (Int, String) -> Result<String>,
    onRequestWithdrawal: suspend (Int, String) -> Result<String>,
    onSelectTransactionFilter: (TransactionType?) -> Unit
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showAddSheet by remember { mutableStateOf(false) }
    var showWithdrawSheet by remember { mutableStateOf(false) }
    var showAllTransactions by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val filteredTransactions = remember(state.transactions, state.selectedTransactionFilter) {
        if (state.selectedTransactionFilter == null) state.transactions
        else state.transactions.filter { it.type == state.selectedTransactionFilter }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        HyperPrimaryTopBar(
            title = "Wallet",
            unreadNotificationsCount = state.unreadNotificationsCount,
            onProfileClick = onOpenProfile,
            onNotificationsClick = onOpenNotifications,
            showSearch = false
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Compact unified balance card
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianBlack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = "TOTAL BALANCE",
                                style = MaterialTheme.typography.labelSmall,
                                color = IceWhite.copy(alpha = 0.65f)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "₹${state.wallet.totalBalance}",
                                style = MaterialTheme.typography.displaySmall,
                                color = IceWhite
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            HorizontalDivider(thickness = 0.75.dp, color = DarkGraphite)
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "WINNING BALANCE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IceWhite.copy(alpha = 0.65f)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "₹${state.wallet.winningBalance}",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = CrimsonRed
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "DEPOSIT BALANCE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IceWhite.copy(alpha = 0.65f)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "₹${state.wallet.depositBalance}",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = IceWhite
                                    )
                                }
                            }
                        }
                    }
                }

                // Capsule action buttons with icons
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HyperPrimaryButton(
                            text = "Add Money",
                            leadingIcon = Icons.Filled.Add,
                            onClick = { showAddSheet = true },
                            modifier = Modifier.weight(1f),
                            testTag = "wallet_add_money_button"
                        )
                        HyperSecondaryButton(
                            text = "Withdraw",
                            leadingIcon = Icons.Filled.ArrowUpward,
                            onClick = { showWithdrawSheet = true },
                            modifier = Modifier.weight(1f),
                            testTag = "wallet_withdraw_button"
                        )
                    }
                }

                feedbackMessage?.let { msg ->
                    item {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonRed,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }

                item {
                    SectionHeader(
                        title = "Recent Transactions",
                        actionText = "View All",
                        onActionClick = { showAllTransactions = true }
                    )
                }

                val recentList = state.transactions.take(4)
                if (recentList.isEmpty()) {
                    item {
                        HyperEmptyState(
                            icon = Icons.Filled.ReceiptLong,
                            title = "No transactions yet",
                            description = "Your deposits, tournament entries, withdrawals, and prizes will show here."
                        )
                    }
                } else {
                    items(recentList, key = { it.id }) { tx ->
                        TransactionRow(
                            transaction = tx,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        WalletAmountSheet(
            title = "Request Deposit",
            helper = "No live payment gateway is connected yet. Enter your payment/UTR reference to submit a Pending verification request — balance is credited only after approval.",
            referenceLabel = "Payment / UTR Reference",
            referencePlaceholder = "e.g. UTR1234567890",
            minAmount = 10,
            maxAmount = 50000,
            ctaText = "Submit Deposit Request",
            onDismiss = { showAddSheet = false },
            onConfirm = { amount, reference ->
                showAddSheet = false
                scope.launch {
                    val result = onRequestDeposit(amount, reference)
                    feedbackMessage = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Unable to submit deposit request." }
                    )
                }
            }
        )
    }

    if (showWithdrawSheet) {
        WalletAmountSheet(
            title = "Request Withdrawal",
            helper = "Eligible Winning Balance: ₹${state.wallet.winningBalance}. Submitted requests are held as Pending until reviewed and paid out.",
            referenceLabel = "UPI ID or Payout Reference",
            referencePlaceholder = "e.g. player@upi",
            minAmount = 50,
            maxAmount = state.wallet.winningBalance,
            ctaText = "Submit Withdrawal Request",
            onDismiss = { showWithdrawSheet = false },
            onConfirm = { amount, payoutNote ->
                showWithdrawSheet = false
                scope.launch {
                    val result = onRequestWithdrawal(amount, payoutNote)
                    feedbackMessage = result.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Unable to submit withdrawal request." }
                    )
                }
            }
        )
    }

    if (showAllTransactions) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAllTransactions = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 20.dp)
            ) {
                Text(
                    text = "All Transactions",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HyperCapsuleChip("All", state.selectedTransactionFilter == null, { onSelectTransactionFilter(null) })
                    TransactionType.entries.forEach { type ->
                        HyperCapsuleChip(
                            label = type.label.replace("Tournament ", ""),
                            selected = state.selectedTransactionFilter == type,
                            onClick = { onSelectTransactionFilter(type) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (filteredTransactions.isEmpty()) {
                    HyperEmptyState(
                        icon = Icons.Filled.ReceiptLong,
                        title = "No matching transactions",
                        description = "No transactions found for the selected filter."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.height(360.dp)
                    ) {
                        items(filteredTransactions, key = { "all_${it.id}" }) { tx ->
                            TransactionRow(transaction = tx)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransactionRow(
    transaction: Transaction,
    modifier: Modifier = Modifier
) {
    val icon = when (transaction.type) {
        TransactionType.DEPOSIT -> Icons.Filled.Add
        TransactionType.WITHDRAWAL -> Icons.Filled.ArrowUpward
        TransactionType.ENTRY_FEE -> Icons.Filled.SportsEsports
        TransactionType.WINNINGS -> Icons.Filled.ArrowDownward
        TransactionType.REFUND -> Icons.Filled.Replay
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = transaction.type.label,
                    tint = if (transaction.isCredit) CrimsonRed else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = transaction.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = transaction.timestamp,
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.mutedText,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${if (transaction.isCredit) "+" else "-"}₹${transaction.amount}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (transaction.isCredit) CrimsonRed else MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(3.dp))
                HyperBadge(
                    text = transaction.status.label.uppercase(),
                    backgroundColor = when (transaction.status) {
                        TransactionStatus.FAILED -> MaterialTheme.colorScheme.primaryContainer
                        else -> HyperTheme.colors.badgeNeutralBg
                    },
                    contentColor = when (transaction.status) {
                        TransactionStatus.FAILED -> MaterialTheme.colorScheme.onPrimaryContainer
                        TransactionStatus.PENDING -> HyperTheme.colors.coralTint
                        TransactionStatus.SUCCESS -> HyperTheme.colors.badgeNeutralText
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletAmountSheet(
    title: String,
    helper: String,
    referenceLabel: String,
    referencePlaceholder: String,
    minAmount: Int,
    maxAmount: Int?,
    ctaText: String,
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
        containerColor = MaterialTheme.colorScheme.surface,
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
            Text(title, style = MaterialTheme.typography.headlineSmall)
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
                testTag = "wallet_amount_input"
            )
            HyperTextField(
                value = referenceText,
                onValueChange = {
                    referenceText = it.take(64)
                    refError = null
                },
                label = referenceLabel,
                placeholder = referencePlaceholder,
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
                text = ctaText,
                onClick = {
                    val err = Validators.validateAmount(amountText, maxBalance = maxAmount, minAmount = minAmount)
                    val cleanRef = referenceText.trim()
                    val rErr = if (cleanRef.length < 5) "Enter a valid reference (min 5 characters)." else null
                    error = err
                    refError = rErr
                    if (err == null && rErr == null) {
                        onConfirm(amountText.toInt(), cleanRef)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "wallet_confirm_amount_button"
            )
        }
    }
}
