package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ErrorOutline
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import androidx.compose.ui.platform.LocalDensity
import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.PlayerProfile
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentDetailsTab
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.GradientHorizontalDivider
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperTopBar
import com.example.ui.components.hyperPressScale
import com.example.ui.components.MicroTagBadge
import com.example.ui.components.ParallelogramButton
import com.example.ui.components.formatInr
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.launch

/**
 * Tournament Details screen matching the web blueprint:
 * - BackTopBar with Match ID copy pill & refresh action
 * - Top beveled summary card (NO Join button inside card)
 * - Optional Registered Room Credentials / Match Result card
 * - 3-Tab Segmented Bar inside bordered Graphite container (`Prize` | `Players`/`Teams` | `Rules`)
 * - Docked bottom action bar with Entry Fee + Parallelogram CTA (bottom nav hidden)
 */
@Composable
fun TournamentDetailsScreen(
    tournament: Tournament?,
    registration: TournamentRegistration?,
    @Suppress("UNUSED_PARAMETER") profile: PlayerProfile,
    walletBalance: Int,
    liveSyncRevision: Long = 0L,
    isRealtimeConnected: Boolean = false,
    onBack: () -> Unit,
    onRefresh: () -> Unit = {},
    onFetchSlots: suspend (Tournament) -> List<TournamentParticipantSlot>,
    onRegister: suspend (String) -> RegistrationResult
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var resultDialog by remember { mutableStateOf<RegistrationResult?>(null) }
    var isRegistering by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(TournamentDetailsTab.PRIZE_DISTRIBUTION) }
    var liveSlots by remember { mutableStateOf<List<TournamentParticipantSlot>>(emptyList()) }
    var slotsLoaded by remember(tournament?.id) { mutableStateOf(false) }

    LaunchedEffect(tournament?.id, tournament?.filledSlots, liveSyncRevision) {
        if (tournament != null) {
            val fetched = onFetchSlots(tournament)
            if (fetched.isNotEmpty()) {
                liveSlots = fetched
                slotsLoaded = true
            }
        }
    }

    val isRegistered = registration != null
    val matchIdCode = remember(tournament?.id) {
        tournament?.id?.take(8)?.uppercase().orEmpty()
    }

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
                    if (tournament != null) {
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(HyperTheme.colors.cardSurface)
                                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
                                .clickable(role = Role.Button) {
                                    clipboard.setText(AnnotatedString(matchIdCode))
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar("Match ID copied: #$matchIdCode")
                                    }
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "ID",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.6.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy Match ID",
                                tint = HyperTheme.colors.supportingText,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    HyperCircleIconButton(
                        icon = Icons.Filled.Refresh,
                        contentDescription = if (isRealtimeConnected) "Live synced — tap to refresh" else "Refresh details",
                        onClick = {
                            onRefresh()
                            tournament?.let { t ->
                                scope.launch {
                                    val fetched = onFetchSlots(t)
                                    if (fetched.isNotEmpty()) {
                                        liveSlots = fetched
                                        slotsLoaded = true
                                    }
                                }
                            }
                        },
                        containerColor = HyperTheme.colors.cardSurface,
                        iconTint = if (isRealtimeConnected) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText,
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
                    onActionClick = onBack,
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                val formatLabel = remember(tournament) {
                    when (tournament.gameMode) {
                        GameMode.CS -> when (tournament.specialFormat) {
                            SpecialFormat.SIX_VS_SIX -> "6V6"
                            SpecialFormat.ONE_VS_ONE -> "1V1"
                            SpecialFormat.TWO_VS_TWO -> "2V2"
                            SpecialFormat.STANDARD -> tournament.matchType.label.uppercase()
                        }
                        GameMode.LW -> when (tournament.specialFormat) {
                            SpecialFormat.ONE_VS_ONE -> "1V1"
                            SpecialFormat.TWO_VS_TWO -> "2V2"
                            else -> if (tournament.matchType == MatchType.SOLO) "1V1" else "2V2"
                        }
                        GameMode.BR -> tournament.matchType.label.uppercase()
                    }
                }
                val headline = "${tournament.gameMode.code} $formatLabel"
                val effectiveFilledSlots = remember(slotsLoaded, liveSlots, tournament.filledSlots) {
                    if (slotsLoaded && liveSlots.isNotEmpty()) liveSlots.count { !it.isEmpty } else tournament.filledSlots
                }
                val effectiveAvailableSlots = (tournament.totalSlots - effectiveFilledSlots).coerceAtLeast(0)
                val effectiveIsFull = tournament.totalSlots > 0 && effectiveFilledSlots >= tournament.totalSlots
                val fillRatio = (effectiveFilledSlots.toFloat() / tournament.totalSlots.coerceAtLeast(1))
                    .coerceIn(0f, 1f)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 900.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // A. Top Beveled Summary Card (no Join button inside)
                        item(key = "summary_card") {
                            ChamferedFrameSurface(
                                cutSize = 14.dp,
                                borderColor = if (tournament.status == TournamentStatus.LIVE) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) else HyperTheme.colors.subtleDivider,
                                containerColor = HyperTheme.colors.cardSurface
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(
                                            modifier = Modifier.width(96.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(13.dp))
                                                    .background(HyperTheme.colors.deepSurface)
                                                    .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(13.dp)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                val logoUrl = tournament.gameLogoUrl?.takeIf { it.isNotBlank() }
                                                if (logoUrl != null) {
                                                    var loadFailed by remember(logoUrl) { mutableStateOf(false) }
                                                    if (loadFailed) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.SportsEsports,
                                                            contentDescription = tournament.gameName,
                                                            tint = HyperTheme.colors.mutedText,
                                                            modifier = Modifier.size(32.dp)
                                                        )
                                                    } else {
                                                        val context = LocalContext.current
                                                        val logoPx = with(LocalDensity.current) { 96.dp.roundToPx() }
                                                        val imageRequest = remember(context, logoUrl, logoPx) {
                                                            ImageRequest.Builder(context)
                                                                .data(logoUrl)
                                                                .size(logoPx)
                                                                .precision(Precision.INEXACT)
                                                                .crossfade(false)
                                                                .build()
                                                        }
                                                        AsyncImage(
                                                            model = imageRequest,
                                                            contentDescription = "${tournament.gameName} — ${tournament.title}",
                                                            contentScale = ContentScale.Crop,
                                                            onError = { loadFailed = true },
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Outlined.SportsEsports,
                                                        contentDescription = tournament.gameName,
                                                        tint = HyperTheme.colors.mutedText,
                                                        modifier = Modifier.size(32.dp)
                                                    )
                                                }
                                                MicroTagBadge(
                                                    text = when {
                                                        tournament.status == TournamentStatus.LIVE -> "LIVE"
                                                        tournament.status == TournamentStatus.UPCOMING && !tournament.registrationOpen -> "CLOSED"
                                                        tournament.status == TournamentStatus.UPCOMING -> "OPEN"
                                                        tournament.status == TournamentStatus.COMPLETED -> "ENDED"
                                                        else -> "CLOSED"
                                                    },
                                                    inverted = tournament.status == TournamentStatus.LIVE,
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(5.dp)
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(CircleShape)
                                                    .background(HyperTheme.colors.elevatedSurface)
                                                    .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.CalendarToday,
                                                    contentDescription = null,
                                                    tint = HyperTheme.colors.mutedText,
                                                    modifier = Modifier.size(9.dp)
                                                )
                                                Text(
                                                    text = tournament.scheduleText,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 8.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = HyperTheme.colors.supportingText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                MicroTagBadge(text = tournament.gameMode.code, inverted = true)
                                                MicroTagBadge(text = formatLabel, textColor = MaterialTheme.colorScheme.onSurface)
                                                MicroTagBadge(text = tournament.mapName, textColor = HyperTheme.colors.supportingText)
                                            }

                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Text(
                                                    text = headline,
                                                    style = MaterialTheme.typography.titleLarge.copy(
                                                        fontWeight = FontWeight.Black,
                                                        fontSize = 20.sp
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = tournament.title,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = HyperTheme.colors.mutedText,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            GradientHorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "PRIZE POOL",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 8.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            letterSpacing = 0.9.sp
                                                        ),
                                                        color = HyperTheme.colors.mutedText
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.EmojiEvents,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSurface,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Text(
                                                            text = formatInr(tournament.prizePool),
                                                            style = MaterialTheme.typography.titleMedium.copy(
                                                                fontWeight = FontWeight.Black,
                                                                fontFeatureSettings = "tnum"
                                                            ),
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .padding(horizontal = 10.dp)
                                                        .fillMaxHeight()
                                                        .width(1.dp)
                                                        .background(HyperTheme.colors.subtleDivider)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "ENTRY FEE",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 8.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            letterSpacing = 0.9.sp
                                                        ),
                                                        color = HyperTheme.colors.mutedText
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.ConfirmationNumber,
                                                            contentDescription = null,
                                                            tint = HyperTheme.colors.supportingText,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Text(
                                                            text = if (tournament.entryFee == 0) "FREE" else formatInr(tournament.entryFee),
                                                            style = MaterialTheme.typography.titleMedium.copy(
                                                                fontWeight = FontWeight.Black,
                                                                fontFeatureSettings = "tnum"
                                                            ),
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Recessed Slot Progress Strip
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(HyperTheme.colors.deepSurface.copy(alpha = 0.85f))
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        val animFillRatio by animateFloatAsState(
                                            targetValue = fillRatio,
                                            animationSpec = HyperMotion.contentProgressSpec(),
                                            label = "details_fill_ratio"
                                        )
                                        LinearProgressIndicator(
                                            progress = { animFillRatio },
                                            color = if (effectiveIsFull) HyperTheme.colors.mutedText else MaterialTheme.colorScheme.primary,
                                            trackColor = HyperTheme.colors.elevatedSurface,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(5.dp)
                                                .clip(CircleShape)
                                        )
                                        Text(
                                            text = "$effectiveFilledSlots/${tournament.totalSlots}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Black,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "•",
                                            color = HyperTheme.colors.subtleDivider
                                        )
                                        Text(
                                            text = if (effectiveIsFull) "FULL" else "$effectiveAvailableSlots left",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = HyperTheme.colors.supportingText
                                        )
                                    }
                                }
                            }
                        }

                        // B. Registered Match Credentials or Results
                        if (registration != null) {
                            item(key = "registered_state") {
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

                        // C. 3-Tab Segmented Bar inside bordered Graphite container
                        item(key = "details_tabs") {
                            DetailsSegmentedTabBar(
                                selectedTab = selectedTab,
                                matchType = tournament.matchType,
                                onSelectTab = { selectedTab = it }
                            )
                        }

                        // D. Tab Content with smooth directional slide + fade
                        item(key = "tab_content_animated") {
                            AnimatedContent(
                                targetState = selectedTab,
                                transitionSpec = {
                                    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                    (slideInHorizontally(tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)) { (it * 0.12f).toInt() * dir } +
                                        fadeIn(tween(HyperMotion.CONTENT_SWAP_MS))) togetherWith
                                        (slideOutHorizontally(tween(160)) { -(it * 0.08f).toInt() * dir } +
                                            fadeOut(tween(130)))
                                },
                                label = "details_tab_content"
                            ) { tab ->
                                when (tab) {
                                    TournamentDetailsTab.PRIZE_DISTRIBUTION -> {
                                        PrizeDistributionTabCard(tournament = tournament)
                                    }

                                    TournamentDetailsTab.PLAYERS -> {
                                        val isSquadMatch = tournament.matchType == MatchType.SQUAD
                                        if (liveSlots.isEmpty()) {
                                            HyperEmptyState(
                                                icon = Icons.Outlined.SportsEsports,
                                                title = if (isSquadMatch) "No Teams Yet" else "No Players Yet",
                                                description = if (isSquadMatch) {
                                                    "Squad slots have not been configured for this tournament."
                                                } else {
                                                    "Player slots have not been configured for this tournament."
                                                }
                                            )
                                        } else {
                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                liveSlots.forEach { slot ->
                                                    PlayerSlotRowCard(
                                                        slot = slot,
                                                        showTeamView = isSquadMatch
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    TournamentDetailsTab.RULES -> {
                                        RulesTabCard(tournament = tournament)
                                    }
                                }
                            }
                        }

                        item { Spacer(modifier = Modifier.height(8.dp)) }
                    }
                }

                // Docked Bottom Action Bar (Upcoming matches)
                if (tournament.status == TournamentStatus.UPCOMING) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(HyperTheme.colors.deepSurface.copy(alpha = 0.96f))
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 900.dp)
                                .align(Alignment.CenterHorizontally)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "ENTRY FEE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    ),
                                    color = HyperTheme.colors.mutedText
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (tournament.entryFee == 0) "FREE" else formatInr(tournament.entryFee),
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Black,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (isRegistered) "Registered" else "$effectiveAvailableSlots left • Bal ${formatInr(walletBalance)}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = HyperTheme.colors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            val isClosed = tournament.status != TournamentStatus.UPCOMING || !tournament.registrationOpen
                            val ctaText = when {
                                isRegistered -> "JOINED"
                                tournament.status == TournamentStatus.LIVE -> "LIVE"
                                tournament.status == TournamentStatus.COMPLETED -> "ENDED"
                                isClosed -> "CLOSED"
                                effectiveIsFull -> "FULL"
                                isRegistering -> "JOINING..."
                                else -> "JOIN NOW"
                            }
                            ParallelogramButton(
                                text = ctaText,
                                enabled = !isRegistered && !isClosed && !effectiveIsFull && !isRegistering,
                                visualHeight = 38.dp,
                                slant = 10.dp,
                                onClick = {
                                    isRegistering = true
                                    scope.launch {
                                        val res = onRegister(tournament.id)
                                        resultDialog = res
                                        if (res is RegistrationResult.Success) {
                                            val fetched = onFetchSlots(tournament)
                                            if (fetched.isNotEmpty()) {
                                                liveSlots = fetched
                                                slotsLoaded = true
                                            }
                                        }
                                        isRegistering = false
                                    }
                                },
                                testTag = "tournament_register_button"
                            )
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
            shape = RoundedCornerShape(21.dp),
            containerColor = HyperTheme.colors.cardSurface,
            icon = {
                Icon(
                    imageVector = if (isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = if (isSuccess) "REGISTRATION CONFIRMED" else "REGISTRATION FAILED",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = when (res) {
                        is RegistrationResult.Success -> buildString {
                            val r = res.registration
                            append("Your slot has been confirmed in My Matches.")
                            r.slotNumber?.let { append("\nSlot: #${it.toString().padStart(2, '0')}") }
                            append("\nFee Paid: ${if (r.entryFeePaid <= 0) "Free (₹0)" else formatInr(r.entryFeePaid)}")
                            r.transactionReference?.let { append("\nTX Ref: $it") }
                            r.playerIgn?.let { append("\nIGN: $it") }
                            r.teamName?.let { append("\nTeam: $it") }
                        }
                        is RegistrationResult.Failure -> res.reason
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.supportingText
                )
            },
            confirmButton = {
                TextButton(onClick = { resultDialog = null }, shape = CircleShape) {
                    Text(
                        "OK",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black)
                    )
                }
            }
        )
    }
}

@Composable
private fun DetailsSegmentedTabBar(
    selectedTab: TournamentDetailsTab,
    matchType: MatchType,
    onSelectTab: (TournamentDetailsTab) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TournamentDetailsTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                val interactionSource = remember { MutableInteractionSource() }
                val bgColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface,
                    animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
                    label = "details_tab_bg_${tab.name}"
                )
                val textColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.mutedText,
                    animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
                    label = "details_tab_text_${tab.name}"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.94f)
                        .clip(CircleShape)
                        .background(bgColor)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true),
                            role = Role.Tab
                        ) { onSelectTab(tab) }
                        .testTag("details_tab_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.labelFor(matchType).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.7.sp
                        ),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
