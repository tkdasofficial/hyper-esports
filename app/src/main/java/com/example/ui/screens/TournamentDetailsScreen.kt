package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.runtime.LaunchedEffect
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.PlayerProfile
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentDetailsTab
import com.example.data.model.TournamentMatch
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.theme.ObsidianBlack
import kotlinx.coroutines.launch

/**
 * Single canonical Tournament Details screen used across Home, Search, and My Matches.
 * Displays banner, Basic Information, slot progress, optional registered-match state
 * (room credentials with dot placeholders OR completed result), exactly three capsule tabs
 * (Prize Distribution, Players, Rules), and state-appropriate registration action.
 */
@Composable
fun TournamentDetailsScreen(
    tournament: Tournament?,
    registration: TournamentRegistration?,
    profile: PlayerProfile,
    walletBalance: Int,
    liveSyncRevision: Long = 0L,
    isRealtimeConnected: Boolean = false,
    onBack: () -> Unit,
    onRefresh: () -> Unit = {},
    onFetchSlots: suspend (Tournament) -> List<TournamentParticipantSlot>,
    onFetchMatches: suspend (String) -> List<TournamentMatch> = { emptyList() },
    onRegister: suspend (String) -> RegistrationResult
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var resultDialog by remember { mutableStateOf<RegistrationResult?>(null) }
    var isRegistering by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(TournamentDetailsTab.PRIZE_DISTRIBUTION) }
    var liveSlots by remember { mutableStateOf<List<TournamentParticipantSlot>>(emptyList()) }
    var liveMatches by remember { mutableStateOf<List<TournamentMatch>>(emptyList()) }

    LaunchedEffect(tournament?.id, tournament?.filledSlots, liveSyncRevision) {
        if (tournament != null) {
            liveSlots = onFetchSlots(tournament)
            liveMatches = onFetchMatches(tournament.id)
        }
    }

    val isRegistered = registration != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "Tournament Details",
                showBack = true,
                onBackClick = onBack,
                rightContent = {
                    HyperCircleIconButton(
                        icon = Icons.Filled.Refresh,
                        contentDescription = if (isRealtimeConnected) "Live synced — tap to refresh" else "Refresh details",
                        onClick = {
                            onRefresh()
                            tournament?.let { t ->
                                scope.launch {
                                    liveSlots = onFetchSlots(t)
                                    liveMatches = onFetchMatches(t.id)
                                }
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        iconTint = if (isRealtimeConnected) CrimsonRed else MaterialTheme.colorScheme.onSurface,
                        testTag = "details_refresh_button"
                    )
                }
            )

            if (tournament == null) {
                HyperEmptyState(
                    icon = Icons.Outlined.SportsEsports,
                    title = "Tournament Not Found",
                    description = "This tournament could not be loaded or is no longer available.",
                    actionLabel = "Go Back",
                    onActionClick = onBack
                )
            } else {
                val previewPainter = if (LocalInspectionMode.current) {
                    painterResource(tournament.imageRes)
                } else null

                val slots = liveSlots

                val formatTag = when {
                    tournament.gameMode == GameMode.LW -> {
                        if (tournament.matchType == MatchType.SOLO) "1V1" else "2V2"
                    }
                    tournament.specialFormat == SpecialFormat.SIX_VS_SIX -> "6V6"
                    else -> null
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // A. Banner with status, title, and core tags
                        item(key = "banner") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .background(ObsidianBlack)
                            ) {
                                AsyncImage(
                                    model = tournament.imageRes,
                                    contentDescription = tournament.title,
                                    placeholder = previewPainter,
                                    error = previewPainter,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    ObsidianBlack.copy(alpha = 0.2f),
                                                    Color.Transparent,
                                                    ObsidianBlack.copy(alpha = 0.92f)
                                                )
                                            )
                                        )
                                )
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HyperBadge(
                                        text = when (tournament.status) {
                                            TournamentStatus.LIVE -> "ONGOING"
                                            TournamentStatus.UPCOMING -> "UPCOMING"
                                            TournamentStatus.COMPLETED -> "COMPLETED"
                                            TournamentStatus.CANCELLED -> "CANCELLED"
                                        },
                                        backgroundColor = if (tournament.status == TournamentStatus.LIVE) {
                                            CrimsonRed
                                        } else {
                                            ObsidianBlack.copy(alpha = 0.82f)
                                        },
                                        contentColor = IceWhite
                                    )
                                    if (formatTag == "6V6") {
                                        HyperBadge(
                                            text = "6V6 SPECIAL",
                                            backgroundColor = ObsidianBlack.copy(alpha = 0.82f),
                                            contentColor = IceWhite
                                        )
                                    }
                                    HyperBadge(
                                        text = tournament.gameVersionLabel.uppercase(),
                                        backgroundColor = ObsidianBlack.copy(alpha = 0.82f),
                                        contentColor = IceWhite
                                    )
                                    if (tournament.isTestData) {
                                        HyperBadge(
                                            text = "TEST",
                                            backgroundColor = HyperTheme.colors.rewardGold.copy(alpha = 0.9f),
                                            contentColor = ObsidianBlack
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = tournament.title,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = IceWhite,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        HyperBadge(
                                            text = tournament.gameMode.code,
                                            backgroundColor = CrimsonRed,
                                            contentColor = IceWhite
                                        )
                                        HyperBadge(
                                            text = if (tournament.gameMode == GameMode.LW && formatTag != null) {
                                                formatTag
                                            } else {
                                                tournament.matchType.label.uppercase()
                                            },
                                            backgroundColor = IceWhite.copy(alpha = 0.18f),
                                            contentColor = IceWhite
                                        )
                                        HyperBadge(
                                            text = tournament.mapName.uppercase(),
                                            backgroundColor = IceWhite.copy(alpha = 0.18f),
                                            contentColor = IceWhite
                                        )
                                    }
                                }
                            }
                        }

                        // B. Basic Tournament Information Card
                        item(key = "basic_info") {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        MetricCell(
                                            label = "ENTRY FEE",
                                            value = if (tournament.entryFee == 0) "Free" else "₹${formatTournamentRupees(tournament.entryFee)}",
                                            valueColor = MaterialTheme.colorScheme.onSurface
                                        )
                                        MetricCell(
                                            label = "PRIZE POOL",
                                            value = "₹${formatTournamentRupees(tournament.prizePool)}",
                                            valueColor = CrimsonRed
                                        )
                                        MetricCell(
                                            label = "SLOTS",
                                            value = "${tournament.filledSlots}/${tournament.totalSlots}",
                                            valueColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    LinearProgressIndicator(
                                        progress = {
                                            (tournament.filledSlots.toFloat() / tournament.totalSlots.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        },
                                        color = CrimsonRed,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape)
                                    )

                                    Text(
                                        text = buildString {
                                            append("${tournament.filledSlots} / ${tournament.totalSlots} Slots Filled")
                                            append("  •  ")
                                            append(
                                                if (tournament.isFull) "MATCH FULL"
                                                else "${tournament.availableSlots} Slots Remaining"
                                            )
                                        },
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (tournament.isFull) FontWeight.Bold else FontWeight.Medium,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = if (tournament.isFull) CrimsonRed else HyperTheme.colors.mutedText
                                    )

                                    HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)

                                    DetailInfoRow(
                                        label = "Game Mode",
                                        value = "${tournament.gameMode.code} (${tournament.gameMode.displayName})"
                                    )
                                    DetailInfoRow(
                                        label = "Match Type",
                                        value = tournament.matchType.label
                                    )
                                    if (tournament.gameMode == GameMode.LW && formatTag != null) {
                                        DetailInfoRow(label = "LW Format", value = formatTag)
                                    }
                                    if (tournament.specialFormat != SpecialFormat.STANDARD) {
                                        DetailInfoRow(label = "Special Format", value = tournament.specialFormat.label)
                                    }
                                    DetailInfoRow(label = "Match Rules", value = tournament.matchRule.label)
                                    DetailInfoRow(
                                        label = "Status",
                                        value = when (tournament.status) {
                                            TournamentStatus.LIVE -> "Ongoing"
                                            TournamentStatus.UPCOMING -> "Upcoming"
                                            TournamentStatus.COMPLETED -> "Completed"
                                            TournamentStatus.CANCELLED -> "Cancelled"
                                        }
                                    )

                                    HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.CalendarToday,
                                            contentDescription = null,
                                            tint = CrimsonRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = tournament.scheduleText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.Map,
                                            contentDescription = null,
                                            tint = CrimsonRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Map: ${tournament.mapName}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    if (tournament.status == TournamentStatus.UPCOMING && !isRegistered) {
                                        Text(
                                            text = "Wallet Balance: ₹${formatTournamentRupees(walletBalance)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }
                                }
                            }
                        }

                        // Free Fire MAX Specs & Custom Room Settings
                        item(key = "freefire_specs") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                FreeFireSpecsCard(tournament = tournament)
                            }
                        }

                        // Live Match Schedule / Rounds from public.matches
                        if (liveMatches.isNotEmpty()) {
                            item(key = "match_schedule") {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    TournamentScheduleCard(matches = liveMatches)
                                }
                            }
                        }

                        // Registered Match State (Credentials w/ dot placeholders OR Completed Result)
                        if (registration != null) {
                            item(key = "registered_state") {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    RegisteredMatchStateCard(
                                        tournament = tournament,
                                        registration = registration,
                                        onCopied = { msg ->
                                            scope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(msg)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        // C. Exactly three capsule filter tabs: Prize Distribution | Players | Rules
                        item(key = "details_tabs") {
                            DetailsTabRow(
                                selectedTab = selectedTab,
                                onSelectTab = { selectedTab = it },
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }

                        // D. Dynamic Tab Content
                        when (selectedTab) {
                            TournamentDetailsTab.PRIZE_DISTRIBUTION -> {
                                item(key = "tab_prizes") {
                                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        PrizeDistributionTabCard(tournament = tournament)
                                    }
                                }
                            }

                            TournamentDetailsTab.PLAYERS -> {
                                if (slots.isEmpty()) {
                                    item(key = "tab_players_empty") {
                                        HyperEmptyState(
                                            icon = Icons.Outlined.SportsEsports,
                                            title = "No Slots Configured",
                                            description = "Player slots have not been configured for this tournament."
                                        )
                                    }
                                } else {
                                    items(
                                        items = slots,
                                        key = { "slot_${tournament.id}_${it.slotNumber}" }
                                    ) { slot ->
                                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                            PlayerSlotRowCard(slot = slot)
                                        }
                                    }
                                }
                            }

                            TournamentDetailsTab.RULES -> {
                                item(key = "tab_rules") {
                                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        RulesTabCard(rules = tournament.rules)
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Action Bar: active Join ONLY when Upcoming, not registered, and not full.
                // Never show an active Join button for Completed or Ongoing tournaments.
                if (tournament.status == TournamentStatus.UPCOMING) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val ctaLabel = when {
                                    isRegistered -> "Already Registered"
                                    tournament.isFull -> "Match Full"
                                    isRegistering -> "Registering..."
                                    else -> "Register • ₹${formatTournamentRupees(tournament.entryFee)}"
                                }
                                HyperPrimaryButton(
                                    text = ctaLabel,
                                    enabled = !isRegistered && !tournament.isFull && !isRegistering,
                                    onClick = {
                                        isRegistering = true
                                        scope.launch {
                                            val res = onRegister(tournament.id)
                                            resultDialog = res
                                            if (res is RegistrationResult.Success) {
                                                liveSlots = onFetchSlots(tournament)
                                            }
                                            isRegistering = false
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 600.dp),
                                    testTag = "tournament_register_button"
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
                .padding(horizontal = 16.dp, vertical = 16.dp)
        )
    }

    resultDialog?.let { res ->
        val isSuccess = res is RegistrationResult.Success
        AlertDialog(
            onDismissRequest = { resultDialog = null },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = if (isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = CrimsonRed,
                    modifier = Modifier.size(30.dp)
                )
            },
            title = {
                Text(
                    text = if (isSuccess) "Registration Confirmed" else "Registration Failed",
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = when (res) {
                        is RegistrationResult.Success -> buildString {
                            val r = res.registration
                            append("Your slot has been confirmed in My Matches.")
                            r.slotNumber?.let { append("\nSlot: #${it.toString().padStart(2, '0')}") }
                            append("\nFee Paid: ${if (r.entryFeePaid <= 0) "Free (₹0)" else "₹${formatTournamentRupees(r.entryFeePaid)}"}")
                            r.transactionReference?.let { append("\nTX Ref: $it") }
                            r.playerIgn?.let { append("\nIGN: $it") }
                            r.teamName?.let { append("\nTeam: $it") }
                        }
                        is RegistrationResult.Failure -> res.reason
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.mutedText
                )
            },
            confirmButton = {
                TextButton(onClick = { resultDialog = null }, shape = CircleShape) {
                    Text("OK", color = CrimsonRed, style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@Composable
private fun DetailsTabRow(
    selectedTab: TournamentDetailsTab,
    onSelectTab: (TournamentDetailsTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TournamentDetailsTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Tab,
                        onClick = { onSelectTab(tab) }
                    )
                    .testTag("details_tab_${tab.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) CrimsonRed else MaterialTheme.colorScheme.surface,
                    border = if (selected) null else BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selected) IceWhite else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, valueColor: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = HyperTheme.colors.mutedText)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = valueColor
        )
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = HyperTheme.colors.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
