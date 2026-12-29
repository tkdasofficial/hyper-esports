package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.DsuFilterCatalog
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.model.GameMode
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.RegistrationResultDialog
import com.example.ui.components.TournamentCard
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Search screen with transformed full-width search header:
 * - Left: circular Back button
 * - Center: full-width inline search input (no duplicate search bar below)
 * - Right: circular Filters toggle button with active-count badge
 * - Collapsible Refine Results panel (Game Mode, Match Type, Special Format, Rule, Status)
 * - Beveled TournamentCard results list
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: HyperUiState,
    onBackToHome: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectGameMode: (GameMode?) -> Unit,
    onSelectMatchType: (MatchType?) -> Unit,
    onSelectSpecialFormat: (SpecialFormat) -> Unit,
    onSelectMatchRule: (MatchRule?) -> Unit,
    onSelectStatus: (TournamentStatus?) -> Unit,
    onClearFilters: () -> Unit,
    onViewTournament: (String) -> Unit,
    onJoinTournament: suspend (String) -> RegistrationResult
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var isSearchFocused by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var isJoining by remember { mutableStateOf(false) }
    var joinDialogResult by remember { mutableStateOf<RegistrationResult?>(null) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    BackHandler {
        focusManager.clearFocus()
        onBackToHome()
    }

    val joinedIds = remember(state.registrations) {
        state.registrations.map { it.tournamentId }.toSet()
    }
    val dsu = LocalDsuRuntime.current
    val gameModeGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_SEARCH_GAME_MODE)
    val matchTypeGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_SEARCH_MATCH_TYPE)
    val specialFormatGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_SEARCH_SPECIAL_FORMAT)
    val matchRuleGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_SEARCH_MATCH_RULE)
    val statusGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_SEARCH_STATUS)
    val locale = dsu.context.localeCode
    val results = state.filteredTournaments
    val activeCount = state.filter.activeFilterCount
    val filtersHighlighted = activeCount > 0 || showFilters
    val searchBorderColor by animateColorAsState(
        targetValue = if (isSearchFocused) {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
        } else {
            HyperTheme.colors.subtleDivider
        },
        animationSpec = tween(durationMillis = 150),
        label = "search_border_color"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Transformed full-width Search Header: [Back] [____ Search Input ____] [Filters]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HyperCircleIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = {
                            focusManager.clearFocus()
                            onBackToHome()
                        },
                        containerColor = HyperTheme.colors.cardSurface,
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        testTag = "search_back_button"
                    )

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(CircleShape)
                            .background(HyperTheme.colors.cardSurface)
                            .border(1.dp, searchBorderColor, CircleShape)
                            .padding(start = 12.dp, end = if (state.filter.query.isNotEmpty()) 4.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = if (isSearchFocused) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
                            modifier = Modifier.size(16.dp)
                        )
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (state.filter.query.isEmpty()) {
                                Text(
                                    text = "Search tournaments, map, mode...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = state.filter.query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .onFocusChanged { isSearchFocused = it.isFocused }
                                    .testTag("search_input")
                            )
                        }
                        if (state.filter.query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onQueryChange("") }
                                    .testTag("search_clear_query"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear search",
                                    tint = HyperTheme.colors.mutedText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        HyperCircleIconButton(
                            icon = Icons.Filled.Tune,
                            contentDescription = if (activeCount > 0) "Toggle Filters ($activeCount active)" else "Toggle Filters",
                            onClick = {
                                focusManager.clearFocus()
                                showFilters = !showFilters
                            },
                            containerColor = if (filtersHighlighted) MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface,
                            iconTint = if (filtersHighlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            borderColor = if (filtersHighlighted) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider,
                            testTag = "search_filter_button"
                        )
                        if (activeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-5).dp, y = 5.dp)
                                    .size(16.dp)
                                    .background(MaterialTheme.colorScheme.onBackground, CircleShape)
                                    .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = activeCount.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        lineHeight = 9.sp
                                    ),
                                    color = MaterialTheme.colorScheme.background,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
            }

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 900.dp),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = if (showFilters) 12.dp else 0.dp,
                        bottom = 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Collapsible Refine Panel (no extra search bar below header)
                    item(key = "refine_panel") {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showFilters,
                            enter = expandVertically(
                                animationSpec = tween(com.example.ui.components.HyperMotion.EXPAND_DURATION_MS, easing = com.example.ui.components.HyperMotion.EaseOutExpo)
                            ) + fadeIn(tween(160)),
                            exit = shrinkVertically(
                                animationSpec = tween(170, easing = com.example.ui.components.HyperMotion.EaseInOutStandard)
                            ) + fadeOut(tween(120))
                        ) {
                            HyperGroupedCard(
                                headerTitle = "Refine Results",
                                headerTrailing = {
                                    if (activeCount > 0) {
                                        Text(
                                            text = "RESET ALL ($activeCount)",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Black,
                                                letterSpacing = 0.6.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier
                                                .clickable { onClearFilters() }
                                                .testTag("search_clear_filters")
                                        )
                                    }
                                }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (gameModeGroup.isVisible) {
                                        val opts = gameModeGroup.visibleOptions(dsu.context.appVersionCode)
                                        if (opts.isNotEmpty()) {
                                            RefineFilterGroup(gameModeGroup.displayName.substringAfter("— ").uppercase()) {
                                                opts.forEach { opt ->
                                                    val mode = if (opt.rule.all) null else opt.rule.toGameModeOrNull()
                                                    if (opt.rule.all || mode != null) {
                                                        HyperCapsuleChip(
                                                            label = opt.displayLabel(locale),
                                                            selected = state.filter.gameMode == mode,
                                                            onClick = { if (gameModeGroup.isEnabled && opt.isEnabled) onSelectGameMode(mode) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (matchTypeGroup.isVisible) {
                                        val opts = matchTypeGroup.visibleOptions(dsu.context.appVersionCode)
                                            .filter { it.rule.all || it.rule.isCompatibleWithGameMode(state.filter.gameMode) }
                                        if (opts.isNotEmpty()) {
                                            RefineFilterGroup(matchTypeGroup.displayName.substringAfter("— ").uppercase()) {
                                                opts.forEach { opt ->
                                                    val type = if (opt.rule.all) null else opt.rule.toMatchTypeOrNull()
                                                    val allowed = type == null || state.filter.gameMode == null ||
                                                        type in state.filter.gameMode.supportedMatchTypes()
                                                    if (allowed && (opt.rule.all || type != null)) {
                                                        HyperCapsuleChip(
                                                            label = opt.displayLabel(locale),
                                                            selected = state.filter.matchType == type,
                                                            onClick = { if (matchTypeGroup.isEnabled && opt.isEnabled) onSelectMatchType(type) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (specialFormatGroup.isVisible && (state.filter.gameMode == GameMode.CS || state.filter.gameMode == GameMode.LW)) {
                                        val opts = specialFormatGroup.visibleOptions(dsu.context.appVersionCode)
                                            .filter { it.rule.isCompatibleWithGameMode(state.filter.gameMode) }
                                        if (opts.isNotEmpty()) {
                                            RefineFilterGroup(specialFormatGroup.displayName.substringAfter("— ").uppercase()) {
                                                opts.forEach { opt ->
                                                    val fmt = opt.rule.toSpecialFormatOrNull() ?: return@forEach
                                                    HyperCapsuleChip(
                                                        label = opt.displayLabel(locale),
                                                        selected = state.filter.specialFormat == fmt,
                                                        onClick = { if (specialFormatGroup.isEnabled && opt.isEnabled) onSelectSpecialFormat(fmt) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (matchRuleGroup.isVisible) {
                                        val opts = matchRuleGroup.visibleOptions(dsu.context.appVersionCode)
                                        if (opts.isNotEmpty()) {
                                            RefineFilterGroup(matchRuleGroup.displayName.substringAfter("— ").uppercase()) {
                                                opts.forEach { opt ->
                                                    val rule = if (opt.rule.all) null else opt.rule.toMatchRuleOrNull()
                                                    if (opt.rule.all || rule != null) {
                                                        HyperCapsuleChip(
                                                            label = opt.displayLabel(locale),
                                                            selected = state.filter.matchRule == rule,
                                                            onClick = { if (matchRuleGroup.isEnabled && opt.isEnabled) onSelectMatchRule(rule) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (statusGroup.isVisible) {
                                        val opts = statusGroup.visibleOptions(dsu.context.appVersionCode)
                                        if (opts.isNotEmpty()) {
                                            RefineFilterGroup(statusGroup.displayName.substringAfter("— ").uppercase()) {
                                                opts.forEach { opt ->
                                                    val st = if (opt.rule.all) null else opt.rule.toTournamentStatusOrNull()
                                                    if (opt.rule.all || st != null) {
                                                        HyperCapsuleChip(
                                                            label = opt.displayLabel(locale),
                                                            selected = state.filter.status == st,
                                                            onClick = { if (statusGroup.isEnabled && opt.isEnabled) onSelectStatus(st) }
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

                    item {
                        HyperSectionLabel(
                            title = "Results",
                            meta = "${results.size} ${if (results.size == 1) "tournament" else "tournaments"}"
                        )
                    }

                    if (results.isEmpty()) {
                        item {
                            HyperEmptyState(
                                icon = Icons.Filled.SearchOff,
                                title = "No Tournaments Found",
                                description = "Try adjusting your search query or clearing active filters.",
                                actionLabel = "Reset Filters",
                                onActionClick = onClearFilters
                            )
                        }
                    } else {
                        items(results, key = { it.id }) { tournament ->
                            TournamentCard(
                                tournament = tournament,
                                isJoined = tournament.id in joinedIds,
                                onViewDetails = onViewTournament,
                                onJoinClick = { id ->
                                    if (!isJoining) {
                                        isJoining = true
                                        scope.launch {
                                            joinDialogResult = onJoinTournament(id)
                                            isJoining = false
                                        }
                                    }
                                },
                                onCopyMatchId = { code ->
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar("Match ID copied: #$code")
                                    }
                                }
                            )
                        }
                    }

                    item { Spacer(modifier = Modifier.height(16.dp)) }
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

    joinDialogResult?.let { res ->
        RegistrationResultDialog(
            result = res,
            onDismiss = { joinDialogResult = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RefineFilterGroup(
    label: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            ),
            color = HyperTheme.colors.mutedText
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            content()
        }
    }
}
