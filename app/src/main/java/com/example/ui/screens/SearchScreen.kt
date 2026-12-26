package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.GameMode
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperTopBar
import com.example.ui.components.RegistrationResultDialog
import com.example.ui.components.TournamentCard
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Search screen matching the web blueprint (`SearchScreen.tsx`):
 * - BackTopBar (`Search Tournaments`, right `Filters` pill toggle)
 * - Rounded-xl search input box
 * - Expandable Refine Results card (Game Mode, Match Type, Special Format, Rule, Status)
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
    var showFilters by remember { mutableStateOf(true) }
    var isJoining by remember { mutableStateOf(false) }
    var joinDialogResult by remember { mutableStateOf<RegistrationResult?>(null) }

    BackHandler { onBackToHome() }

    val joinedIds = remember(state.registrations) {
        state.registrations.map { it.tournamentId }.toSet()
    }
    val availableMatchTypes = state.filter.gameMode?.supportedMatchTypes() ?: MatchType.entries
    val results = state.filteredTournaments
    val activeCount = state.filter.activeFilterCount

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(
                title = "Search Tournaments",
                showBack = true,
                onBackClick = {
                    focusManager.clearFocus()
                    onBackToHome()
                },
                rightContent = {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (activeCount > 0 || showFilters) MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface)
                            .border(1.dp, if (activeCount > 0 || showFilters) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider, CircleShape)
                            .clickable(role = Role.Button) { showFilters = !showFilters }
                            .padding(horizontal = 12.dp)
                            .testTag("search_filter_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Toggle Filters",
                            tint = if (activeCount > 0 || showFilters) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (activeCount > 0) "Filters ($activeCount)" else "Filters",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp
                            ),
                            color = if (activeCount > 0 || showFilters) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 900.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Search Input
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(HyperTheme.colors.cardSurface)
                                .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = HyperTheme.colors.mutedText,
                                modifier = Modifier.size(18.dp)
                            )
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (state.filter.query.isEmpty()) {
                                    Text(
                                        text = "Search by title, map, mode (BR, CS, LW)...",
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
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_input")
                                )
                            }
                            if (state.filter.query.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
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
                    }

                    // Expandable Refine Panel
                    if (showFilters) {
                        item {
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
                                    RefineFilterGroup("GAME MODE") {
                                        HyperCapsuleChip("Any", state.filter.gameMode == null, { onSelectGameMode(null) })
                                        GameMode.entries.forEach { mode ->
                                            HyperCapsuleChip(mode.code, state.filter.gameMode == mode, { onSelectGameMode(mode) })
                                        }
                                    }
                                    RefineFilterGroup("MATCH TYPE") {
                                        HyperCapsuleChip("Any", state.filter.matchType == null, { onSelectMatchType(null) })
                                        availableMatchTypes.forEach { type ->
                                            HyperCapsuleChip(type.label, state.filter.matchType == type, { onSelectMatchType(type) })
                                        }
                                    }
                                    if (state.filter.gameMode == GameMode.CS || state.filter.gameMode == GameMode.LW) {
                                        RefineFilterGroup("SPECIAL FORMAT") {
                                            val validFormats = if (state.filter.gameMode == GameMode.CS) {
                                                SpecialFormat.entries
                                            } else {
                                                listOf(SpecialFormat.STANDARD, SpecialFormat.ONE_VS_ONE, SpecialFormat.TWO_VS_TWO)
                                            }
                                            validFormats.forEach { fmt ->
                                                HyperCapsuleChip(fmt.label, state.filter.specialFormat == fmt, { onSelectSpecialFormat(fmt) })
                                            }
                                        }
                                    }
                                    RefineFilterGroup("RULE") {
                                        HyperCapsuleChip("Any", state.filter.matchRule == null, { onSelectMatchRule(null) })
                                        MatchRule.entries.forEach { rule ->
                                            HyperCapsuleChip(rule.label, state.filter.matchRule == rule, { onSelectMatchRule(rule) })
                                        }
                                    }
                                    RefineFilterGroup("STATUS") {
                                        HyperCapsuleChip("Any", state.filter.status == null, { onSelectStatus(null) })
                                        listOf(
                                            TournamentStatus.UPCOMING,
                                            TournamentStatus.LIVE,
                                            TournamentStatus.COMPLETED
                                        ).forEach { st ->
                                            HyperCapsuleChip(st.label, state.filter.status == st, { onSelectStatus(st) })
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
