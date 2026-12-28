package com.example.ui.dsu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.BannerKind
import com.example.data.dsu.DsuAction
import com.example.data.dsu.DsuBlock
import com.example.data.dsu.DsuEnvelope
import com.example.data.dsu.DsuMatchCardData
import com.example.data.supabase.SupabaseDateFormatter
import com.example.ui.components.SafeMarkdownText
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Reusable Dynamic System Updates Rendering Engine (DSU v1.0) in Hyper eSports Obsidian Monochrome.
 * Converts validated server-driven [DsuEnvelope] blocks into native Compose UI with
 * strict route allowlisting, accessible 48.dp touch targets, and zero raw HTML/Markdown leakage.
 */
@Composable
fun DynamicEnvelopeView(
    envelope: DsuEnvelope,
    isAuthenticated: Boolean,
    isStreaming: Boolean = false,
    onNavigateRoute: (String) -> Unit,
    onJoinMatch: suspend (matchId: String) -> Result<String>,
    onUpdatePassword: suspend (newPassword: String) -> Result<Unit>,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        envelope.content.forEachIndexed { idx, block ->
            val streamTail = isStreaming && idx == envelope.content.lastIndex
            when (block) {
                is DsuBlock.Heading -> Text(
                    text = block.text,
                    style = if (block.level <= 2) {
                        MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
                    } else {
                        MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    },
                    color = MaterialTheme.colorScheme.onSurface
                )

                is DsuBlock.Paragraph -> SafeMarkdownText(markdown = block.text, isStreaming = streamTail)

                is DsuBlock.Caption -> Text(
                    text = block.text,
                    style = MaterialTheme.typography.labelSmall,
                    color = HyperTheme.colors.mutedText
                )

                is DsuBlock.MarkdownBlock -> SafeMarkdownText(markdown = block.markdown, isStreaming = streamTail)

                is DsuBlock.BulletList -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEach { item ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text("•", color = HyperTheme.colors.supportingText, fontWeight = FontWeight.Bold)
                            SafeMarkdownText(markdown = item, modifier = Modifier.weight(1f))
                        }
                    }
                }

                is DsuBlock.NumberedList -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEachIndexed { i, item ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "${i + 1}.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = HyperTheme.colors.supportingText,
                                modifier = Modifier.widthIn(min = 20.dp)
                            )
                            SafeMarkdownText(markdown = item, modifier = Modifier.weight(1f))
                        }
                    }
                }

                is DsuBlock.Checklist -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEach { (label, checked) ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                contentDescription = if (checked) "Completed" else "Pending",
                                tint = if (checked) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                is DsuBlock.Table -> DsuTableCard(headers = block.headers, rows = block.rows)

                is DsuBlock.KeyValueCard -> Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HyperTheme.colors.cardSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = block.title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        block.rows.forEachIndexed { rowIdx, kv ->
                            if (rowIdx > 0) HorizontalDivider(color = HyperTheme.colors.subtleDivider.copy(alpha = 0.65f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = kv.key,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText
                                )
                                Text(
                                    text = kv.value,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                is DsuBlock.MatchList -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    block.items.forEach { match ->
                        DsuMatchCard(
                            match = match,
                            isAuthenticated = isAuthenticated,
                            onViewDetails = { onNavigateRoute("tournament_details/${match.id}") },
                            onJoinConfirmed = {
                                onJoinMatch(match.id)
                            },
                            onToast = onToast
                        )
                    }
                }

                is DsuBlock.WalletCard -> DsuWalletCard(
                    totalBalance = block.totalBalance,
                    depositBalance = block.depositBalance,
                    winningBalance = block.winningBalance,
                    onOpenWallet = { onNavigateRoute("wallet") }
                )

                is DsuBlock.PaymentCard -> DsuPaymentCard(
                    card = block,
                    onViewDetails = {
                        if (block.orderId.isNotBlank()) {
                            onNavigateRoute("transaction_details/${block.orderId}")
                        } else {
                            onNavigateRoute("wallet")
                        }
                    }
                )

                is DsuBlock.SupportTicketCard -> DsuStatusTile(
                    icon = Icons.Outlined.ConfirmationNumber,
                    title = "Ticket ${block.ticketCode}",
                    badge = block.status.replace('_', ' ').uppercase(Locale.US),
                    subtitle = block.text
                )

                is DsuBlock.StatusCard -> DsuStatusTile(
                    icon = Icons.Outlined.Info,
                    title = block.title,
                    badge = block.status.replace('_', ' ').uppercase(Locale.US),
                    subtitle = block.text
                )

                is DsuBlock.Banner -> DsuBannerCard(kind = block.kind, title = block.title, text = block.text)

                is DsuBlock.ExpandableCard -> DsuExpandableCard(title = block.title, body = block.body)

                is DsuBlock.ActionGroup -> DsuActionRow(actions = block.actions, onAction = onNavigateRoute)

                is DsuBlock.WorkflowCard -> when (block.workflowKey) {
                    "password_change" -> DsuPasswordChangeWorkflowCard(
                        title = block.title,
                        authProvider = block.authProvider,
                        minLength = block.minLength,
                        isAuthenticated = isAuthenticated,
                        onUpdatePassword = onUpdatePassword,
                        onToast = onToast
                    )
                    "account_profile" -> Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = HyperTheme.colors.cardSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(HyperTheme.colors.elevatedSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(block.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                Text("Update display name, IGN, or Game UID safely.", style = MaterialTheme.typography.bodySmall, color = HyperTheme.colors.mutedText)
                            }
                            Button(
                                onClick = { onNavigateRoute(block.route ?: "player_details") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Open")
                            }
                        }
                    }
                    else -> Unit
                }

                DsuBlock.Divider -> HorizontalDivider(color = HyperTheme.colors.subtleDivider.copy(alpha = 0.8f))

                is DsuBlock.UnsupportedFallback -> Unit // Gracefully skip unknown components without crashing
            }
        }

        if (!isStreaming && envelope.actions.isNotEmpty()) {
            DsuActionRow(actions = envelope.actions, onAction = onNavigateRoute)
        }
    }
}

@Composable
private fun DsuTableCard(headers: List<String>, rows: List<List<String>>) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier
                    .background(HyperTheme.colors.elevatedSurface)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                headers.forEach { h ->
                    Text(
                        text = h,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.widthIn(min = 90.dp, max = 180.dp)
                    )
                }
            }
            rows.forEach { row ->
                HorizontalDivider(color = HyperTheme.colors.subtleDivider)
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    row.forEach { cell ->
                        Text(
                            text = cell,
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.supportingText,
                            modifier = Modifier.widthIn(min = 90.dp, max = 180.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DsuMatchCard(
    match: DsuMatchCardData,
    isAuthenticated: Boolean,
    onViewDetails: () -> Unit,
    onJoinConfirmed: suspend () -> Result<String>,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var showConfirm by remember { mutableStateOf(false) }
    var isJoining by remember { mutableStateOf(false) }
    var localJoined by remember(match.id, match.isRegistered) { mutableStateOf(match.isRegistered) }

    val feeLabel = if (match.entryFee <= 0.0) "FREE" else "₹${String.format(Locale.US, "%.0f", match.entryFee)}"
    val prizeLabel = "₹${String.format(Locale.US, "%.0f", match.prizePool)}"
    val slotFraction = if (match.maxSlots > 0) (match.filledSlots.toFloat() / match.maxSlots.toFloat()).coerceIn(0f, 1f) else 0f
    val startsLabel = remember(match.startsAt) {
        if (match.startsAt.isNotBlank()) SupabaseDateFormatter.formatDateTime(match.startsAt) else "Scheduled"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dsu_match_card_${match.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HyperTheme.colors.elevatedSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.SportsEsports,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = match.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.5.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${match.gameMode} · ${match.teamFormat} · ${match.region}${if (match.mapName.isNotBlank()) " · ${match.mapName}" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = HyperTheme.colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = HyperTheme.colors.elevatedSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                ) {
                    Text(
                        text = if (localJoined) "JOINED" else "OPEN",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MatchStatMini(label = "ENTRY", value = feeLabel)
                MatchStatMini(label = "PRIZE POOL", value = prizeLabel)
                MatchStatMini(label = "SLOTS LEFT", value = "${match.availableSlots}/${match.maxSlots}")
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(
                    progress = { slotFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.onSurface,
                    trackColor = HyperTheme.colors.elevatedSurface
                )
                Text(
                    text = "Starts: $startsLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = HyperTheme.colors.mutedText
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onViewDetails,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dsu_match_view_${match.id}")
                ) {
                    Text("View Details", fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                val canJoin = isAuthenticated && match.registrationOpen && match.availableSlots > 0 && !localJoined && !isJoining
                Button(
                    onClick = {
                        if (!isAuthenticated) {
                            onToast("Please sign in to join a match.")
                        } else {
                            showConfirm = true
                        }
                    },
                    enabled = canJoin || !isAuthenticated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dsu_match_join_${match.id}")
                ) {
                    if (isJoining) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(if (localJoined) "Joined" else "Join Match", fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            containerColor = HyperTheme.colors.elevatedSurface,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Confirm Registration", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Join ${match.title} (${match.gameMode} · ${match.teamFormat})? Entry fee: $feeLabel.",
                    color = HyperTheme.colors.supportingText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        isJoining = true
                        scope.launch {
                            val res = onJoinConfirmed()
                            isJoining = false
                            res.onSuccess { msg ->
                                localJoined = true
                                onToast(msg)
                            }.onFailure { err ->
                                onToast(err.message ?: "Unable to join match.")
                            }
                        }
                    }
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MatchStatMini(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.6.sp),
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 13.5.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DsuWalletCard(
    totalBalance: Double,
    depositBalance: Double,
    winningBalance: Double,
    onOpenWallet: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                Text("Wallet Balance", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
            }
            Text(
                text = "₹${String.format(Locale.US, "%.2f", totalBalance)}",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black),
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                MatchStatMini("DEPOSIT", "₹${String.format(Locale.US, "%.2f", depositBalance)}")
                MatchStatMini("WINNINGS", "₹${String.format(Locale.US, "%.2f", winningBalance)}")
            }
            OutlinedButton(
                onClick = onOpenWallet,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Open Wallet", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DsuPaymentCard(card: DsuBlock.PaymentCard, onViewDetails: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = card.orderCode,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = card.status.replace('_', ' ').uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = HyperTheme.colors.supportingText
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                MatchStatMini("AMOUNT", "₹${String.format(Locale.US, "%.2f", card.amount)}")
                MatchStatMini("ATTEMPTS", card.attempts.toString())
            }
            if (card.slaLabel.isNotBlank()) {
                Text("Review estimate: ${card.slaLabel}", style = MaterialTheme.typography.bodySmall, color = HyperTheme.colors.mutedText)
            }
            if (card.rejectionReason.isNotBlank()) {
                DsuBannerCard(BannerKind.WARNING, "Reason", card.rejectionReason)
            }
            OutlinedButton(
                onClick = onViewDetails,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("View Order Details", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DsuStatusTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    badge: String,
    subtitle: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = HyperTheme.colors.mutedText)
                }
            }
            Surface(shape = CircleShape, color = HyperTheme.colors.elevatedSurface) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun DsuBannerCard(kind: BannerKind, title: String, text: String) {
    val icon = when (kind) {
        BannerKind.INFO -> Icons.Outlined.Info
        BannerKind.WARNING -> Icons.Outlined.WarningAmber
        BannerKind.SUCCESS -> Icons.Filled.CheckCircle
        BannerKind.ERROR -> Icons.Outlined.ErrorOutline
    }
    val accent = when (kind) {
        BannerKind.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(accent))
            Row(
                modifier = Modifier.weight(1f).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (title.isNotBlank()) {
                        Text(title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                    }
                    SafeMarkdownText(markdown = text)
                }
            }
        }
    }
}

@Composable
private fun DsuExpandableCard(title: String, body: String) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(14.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand"
                )
            }
            AnimatedVisibility(visible = expanded) {
                SafeMarkdownText(markdown = body)
            }
        }
    }
}

@Composable
private fun DsuActionRow(actions: List<DsuAction>, onAction: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        actions.forEach { action ->
            Surface(
                onClick = { onAction(action.route) },
                shape = RoundedCornerShape(14.dp),
                color = if (action.style == "primary") MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface,
                border = if (action.style == "primary") null else BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                modifier = Modifier.height(48.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (action.style == "primary") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = if (action.style == "primary") MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

/**
 * Secure password change workflow card.
 * Plaintext password values stay ONLY in local ephemeral Compose state, go straight
 * to Supabase Auth (`PUT /auth/v1/user`), and are cleared immediately after submission.
 */
@Composable
private fun DsuPasswordChangeWorkflowCard(
    title: String,
    authProvider: String,
    minLength: Int,
    isAuthenticated: Boolean,
    onUpdatePassword: suspend (String) -> Result<Unit>,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var newPw by remember { mutableStateOf("") }
    var confirmPw by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isOAuthAccount = authProvider.isNotBlank() && !authProvider.equals("email", ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dsu_password_workflow_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            }

            if (completed) {
                DsuBannerCard(BannerKind.SUCCESS, "Password Updated", "Your password was updated securely.")
            } else if (!isAuthenticated) {
                DsuBannerCard(BannerKind.INFO, "Sign In Required", "Please sign in first to update your password.")
            } else if (isOAuthAccount) {
                DsuBannerCard(
                    BannerKind.INFO,
                    "Managed by ${authProvider.replaceFirstChar { it.uppercaseChar() }}",
                    "Your account signs in with ${authProvider.replaceFirstChar { it.uppercaseChar() }}. Please update your password directly in your ${authProvider.replaceFirstChar { it.uppercaseChar() }} account security settings."
                )
            } else {
                OutlinedTextField(
                    value = newPw,
                    onValueChange = {
                        newPw = it
                        errorMsg = null
                    },
                    label = { Text("New Password") },
                    singleLine = true,
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPw = !showPw }) {
                            Icon(
                                imageVector = if (showPw) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showPw) "Hide password" else "Show password"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPw,
                    onValueChange = {
                        confirmPw = it
                        errorMsg = null
                    },
                    label = { Text("Confirm Password") },
                    singleLine = true,
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = {
                        when {
                            newPw.length < minLength -> errorMsg = "Password must be at least $minLength characters."
                            newPw != confirmPw -> errorMsg = "Passwords do not match."
                            else -> {
                                submitting = true
                                val pwToSubmit = newPw
                                scope.launch {
                                    val res = onUpdatePassword(pwToSubmit)
                                    submitting = false
                                    res.onSuccess {
                                        newPw = ""
                                        confirmPw = ""
                                        completed = true
                                        onToast("Password updated securely")
                                    }.onFailure { err ->
                                        errorMsg = err.message ?: "Unable to update password."
                                    }
                                }
                            }
                        }
                    },
                    enabled = !submitting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    if (submitting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text("Update Password", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
