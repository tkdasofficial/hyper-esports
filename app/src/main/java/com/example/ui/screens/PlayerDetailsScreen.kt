package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.validation.Validators
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.DobVisualTransformation
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MonogramAvatarTile
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState

/**
 * Player Details screen matching the web blueprint reference:
 * beveled compact identity summary card + grouped `Identity & Game Info` rows + monochrome edit sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerDetailsScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onSaveDetails: (
        legalName: String,
        username: String,
        dob: String,
        ign: String,
        uid: String,
        onComplete: (String?) -> Unit
    ) -> Unit
) {
    val profile = state.profile
    var showEditSheet by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(
            title = "Player Details",
            showBack = true,
            onBackClick = onBack,
            rightContent = {
                HyperCircleIconButton(
                    icon = Icons.Filled.Edit,
                    contentDescription = "Edit Player Details",
                    onClick = { showEditSheet = true },
                    containerColor = HyperTheme.colors.cardSurface,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    testTag = "player_details_edit_button"
                )
            }
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Beveled Identity Summary Card
                ChamferedFrameSurface {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        MonogramAvatarTile(
                            label = profile.ign.ifBlank { profile.username },
                            size = 56.dp,
                            inverted = true,
                            cornerRadius = 12.dp
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.ign.ifBlank { "Player" },
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (profile.isVerified) {
                                    Icon(
                                        imageVector = Icons.Filled.Verified,
                                        contentDescription = "Verified player",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Text(
                                text = "@${profile.username} • UID ${profile.gameUid}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = HyperTheme.colors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Ensure your Free Fire IGN and UID match in-game for payout verification.",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = HyperTheme.colors.mutedText
                            )
                        }
                    }
                }

                // Personal Information Grouped Card
                HyperGroupedCard(
                    headerTitle = "Identity & Personal Info",
                    headerIcon = Icons.Filled.Person
                ) {
                    InfoFieldRow("Legal Name", profile.legalName)
                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    InfoFieldRow("Username", "@${profile.username}")
                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    InfoFieldRow("Date of Birth", profile.dateOfBirth)
                }

                // Game Account Grouped Card
                HyperGroupedCard(
                    headerTitle = "Garena Free Fire",
                    headerIcon = Icons.Filled.SportsEsports
                ) {
                    InfoFieldRow("In-Game Name (IGN)", profile.ign)
                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                    InfoFieldRow("Game UID", profile.gameUid)
                }

                HyperPrimaryButton(
                    text = "Edit Player Details",
                    leadingIcon = Icons.Filled.Edit,
                    onClick = { showEditSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "player_details_edit_cta"
                )
            }
        }
    }

    if (showEditSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var name by remember { mutableStateOf(profile.legalName) }
        var username by remember { mutableStateOf(profile.username) }
        var dobDigits by remember { mutableStateOf(profile.dateOfBirth.filter { it.isDigit() }.take(8)) }
        val dobVisualTransformation = remember { DobVisualTransformation() }
        var ign by remember { mutableStateOf(profile.ign) }
        var uid by remember { mutableStateOf(profile.gameUid) }

        var nameErr by remember { mutableStateOf<String?>(null) }
        var userErr by remember { mutableStateOf<String?>(null) }
        var dobErr by remember { mutableStateOf<String?>(null) }
        var ignErr by remember { mutableStateOf<String?>(null) }
        var uidErr by remember { mutableStateOf<String?>(null) }

        var isSaving by remember { mutableStateOf(false) }
        var saveError by remember { mutableStateOf<String?>(null) }

        ModalBottomSheet(
            onDismissRequest = { if (!isSaving) showEditSheet = false },
            sheetState = sheetState,
            containerColor = HyperTheme.colors.cardSurface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "EDIT PLAYER DETAILS",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                HyperTextField(name, { name = it; nameErr = null; saveError = null }, "Legal Name", error = nameErr)
                HyperTextField(username, { username = it; userErr = null; saveError = null }, "Username", error = userErr)
                HyperTextField(
                    value = dobDigits,
                    onValueChange = { raw ->
                        dobDigits = raw.filter { it.isDigit() }.take(8)
                        dobErr = null
                        saveError = null
                    },
                    label = "Date of Birth (DD/MM/YYYY)",
                    placeholder = "01/01/2001",
                    error = dobErr,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = dobVisualTransformation
                )
                HyperTextField(ign, { ign = it; ignErr = null; saveError = null }, "Free Fire IGN", error = ignErr)
                HyperTextField(
                    uid,
                    { uid = it.filter { c -> c.isDigit() }.take(12); uidErr = null; saveError = null },
                    "Game UID",
                    error = uidErr,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (!saveError.isNullOrBlank()) {
                    Text(
                        text = saveError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                HyperPrimaryButton(
                    text = "Save Changes",
                    isLoading = isSaving,
                    onClick = {
                        val formattedDob = Validators.formatDobDigits(dobDigits)
                        val nE = Validators.validateLegalName(name)
                        val uE = Validators.validateUsername(username, emptySet(), profile.username)
                        val dE = Validators.validateDateOfBirth(formattedDob)
                        val iE = Validators.validateIgn(ign)
                        val gE = Validators.validateGameUid(uid)
                        nameErr = nE; userErr = uE; dobErr = dE; ignErr = iE; uidErr = gE
                        if (nE == null && uE == null && dE == null && iE == null && gE == null) {
                            isSaving = true
                            saveError = null
                            onSaveDetails(name, username, formattedDob, ign, uid) { err ->
                                isSaving = false
                                if (err == null) {
                                    showEditSheet = false
                                } else {
                                    saveError = err
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "save_player_details_button"
                )
            }
        }
    }
}

@Composable
private fun InfoFieldRow(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                fontSize = 10.sp
            ),
            color = HyperTheme.colors.mutedText
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
