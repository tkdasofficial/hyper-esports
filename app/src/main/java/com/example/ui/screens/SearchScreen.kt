package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.GameMode
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.RegistrationResult
import com.example.data.model.SpecialFormat
import com.example.data.model.TournamentStatus
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.RegistrationResultDialog
import com.example.ui.components.TournamentCard
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState

/**
 * Search replaces Home seamlessly with the header itself transformed into a capsule search bar.
 * - Left: Circular Back button
 * - Center: Inline capsule search input inside the header (no duplicate search bar below)
 * - Right: Circular Filter button
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var isJoining by remember { mutableStateOf(false) }
    BackHandler { onBackToHome() }

    var showFilterSheet by remember { mutableStateOf(false) }
    var showMatchTypeDropdown by remember { mutableStateOf(false) }
    var joinDialogResult by remember { mutableStateOf<RegistrationResult?>(null) }
    var isSearchFocused by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val joinedIds = remember(state.registrations) {
        state.registrations.map { it.tournamentId }.toSet()
    }

    val availableMatchTypes: List<MatchType> = state.filter.gameMode?.supportedMatchTypes()
        ?: MatchType.entries

    val results = state.filteredTournaments

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Transformed Search Header Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(horizontal = 8.dp),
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
                    containerColor = MaterialTheme.colorScheme.surface,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    testTag = "topbar_back_button"
                )

                // Capsule Search Bar integrated directly in the header
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (isSearchFocused) 1.25.dp else 1.dp,
                        color = if (isSearchFocused) CrimsonRed else HyperTheme.colors.subtleDivider
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, end = if (state.filter.query.isNotEmpty()) 4.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = if (isSearchFocused) CrimsonRed else HyperTheme.colors.mutedText,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (state.filter.query.isEmpty()) {
                                Text(
                                    text = "Search tournaments...",
                                    style = MaterialTheme.typography.bodyMedium,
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
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(CrimsonRed),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { focusManager.clearFocus() }
                                ),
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
                                    .size(34.dp)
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

                HyperCircleIconButton(
                    icon = Icons.Filled.FilterList,
                    contentDescription = "Advanced Filters",
                    onClick = { showFilterSheet = true },
                    containerColor = if (state.filter.activeFilterCount > 0) {
                        CrimsonRed
                    } else MaterialTheme.colorScheme.surface,
                    iconTint = if (state.filter.activeFilterCount > 0) {
                        IceWhite
                    } else MaterialTheme.colorScheme.onSurface,
                    testTag = "search_filter_button"
                )
            }
            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
        }

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
            ) {
                // Horizontally scrollable capsule filter row directly below transformed header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Single Match Type dropdown capsule chip
                    Box {
                        HyperCapsuleChip(
                            label = "Type: ${state.filter.matchType?.label ?: "All"}",
                            selected = state.filter.matchType != null,
                            trailingIcon = Icons.Filled.ArrowDropDown,
                            onClick = { showMatchTypeDropdown = true },
                            testTag = "match_type_dropdown_chip"
                        )
                        DropdownMenu(
                            expanded = showMatchTypeDropdown,
                            onDismissRequest = { showMatchTypeDropdown = false },
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            DropdownMenuItem(
                                text = { Text("All Types") },
                                onClick = {
                                    onSelectMatchType(null)
                                    showMatchTypeDropdown = false
                                }
                            )
                            availableMatchTypes.forEach { type ->
                                DropdownMenuItem(
                                    text = { Text(type.label) },
                                    onClick = {
                                        onSelectMatchType(type)
                                        showMatchTypeDropdown = false
                                    }
                                )
                            }
                        }
                    }

                    // Compact Game Mode capsules
                    HyperCapsuleChip(
                        label = "All",
                        selected = state.filter.gameMode == null,
                        onClick = { onSelectGameMode(null) },
                        testTag = "search_mode_all"
                    )
                    GameMode.entries.forEach { mode ->
                        HyperCapsuleChip(
                            label = mode.code,
                            selected = state.filter.gameMode == mode,
                            onClick = { onSelectGameMode(mode) },
                            testTag = "search_mode_${mode.code.lowercase()}"
                        )
                    }

                    // Advanced filter trigger capsule
                    HyperCapsuleChip(
                        label = if (state.filter.activeFilterCount > 0) {
                            "Filters (${state.filter.activeFilterCount})"
                        } else "More",
                        selected = state.filter.activeFilterCount > 0,
                        onClick = { showFilterSheet = true },
                        testTag = "open_filters_chip"
                    )

                    if (state.filter.activeFilterCount > 0) {
                        TextButton(
                            onClick = onClearFilters,
                            shape = CircleShape,
                            modifier = Modifier.testTag("search_clear_filters")
                        ) {
                            Text("Clear", color = CrimsonRed, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Text(
                    text = "${results.size} ${if (results.size == 1) "tournament" else "tournaments"} found",
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                if (results.isEmpty()) {
                    HyperEmptyState(
                        icon = Icons.Filled.SearchOff,
                        title = "No matching tournaments",
                        description = "Try adjusting your search keywords or clearing active filters.",
                        actionLabel = "Clear Filters",
                        onActionClick = onClearFilters
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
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
                                }
                            )
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tournament Filters", style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onClearFilters, shape = CircleShape) {
                        Text("Reset", color = CrimsonRed)
                    }
                }
                HorizontalDivider(color = HyperTheme.colors.subtleDivider)
                Spacer(modifier = Modifier.height(14.dp))

                FilterSectionTitle("Game Mode")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HyperCapsuleChip("All", state.filter.gameMode == null, { onSelectGameMode(null) })
                    GameMode.entries.forEach { mode ->
                        HyperCapsuleChip(mode.code, state.filter.gameMode == mode, { onSelectGameMode(mode) })
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                FilterSectionTitle("Match Type")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HyperCapsuleChip("All", state.filter.matchType == null, { onSelectMatchType(null) })
                    availableMatchTypes.forEach { type ->
                        HyperCapsuleChip(type.label, state.filter.matchType == type, { onSelectMatchType(type) })
                    }
                }

                // 6v6 ONLY appears when CS is selected
                if (state.filter.gameMode == GameMode.CS) {
                    Spacer(modifier = Modifier.height(14.dp))
                    FilterSectionTitle("Special Format")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpecialFormat.entries.forEach { format ->
                            HyperCapsuleChip(
                                label = format.label,
                                selected = state.filter.specialFormat == format,
                                onClick = { onSelectSpecialFormat(format) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                FilterSectionTitle("Match Rules")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HyperCapsuleChip("All", state.filter.matchRule == null, { onSelectMatchRule(null) })
                    MatchRule.entries.forEach { rule ->
                        HyperCapsuleChip(rule.label, state.filter.matchRule == rule, { onSelectMatchRule(rule) })
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                FilterSectionTitle("Status")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HyperCapsuleChip("All", state.filter.status == null, { onSelectStatus(null) })
                    TournamentStatus.entries.forEach { status ->
                        HyperCapsuleChip(status.label, state.filter.status == status, { onSelectStatus(status) })
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HyperSecondaryButton(
                        text = "Clear",
                        onClick = onClearFilters,
                        modifier = Modifier.weight(1f)
                    )
                    HyperPrimaryButton(
                        text = "Apply (${results.size})",
                        onClick = { showFilterSheet = false },
                        modifier = Modifier.weight(1f),
                        testTag = "apply_filters_button"
                    )
                }
            }
        }
    }

    joinDialogResult?.let { res ->
        RegistrationResultDialog(
            result = res,
            onDismiss = { joinDialogResult = null }
        )
    }
}

@Composable
private fun FilterSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = HyperTheme.colors.mutedText,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}
