package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.HyperBadge
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTopBar
import com.example.ui.components.TeamLogoAvatar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState

/**
 * Profile screen — strictly NO primary bottom navigation displayed.
 */
@Composable
fun ProfileScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onOpenTeam: () -> Unit,
    onOpenPlayerDetails: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onLogoutConfirmed: () -> Unit
) {
    val profile = state.profile
    var showLogoutDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(
            title = "Profile",
            showBack = true,
            onBackClick = onBack,
            rightContent = {
                HyperCircleIconButton(
                    icon = Icons.Filled.Edit,
                    contentDescription = "Edit Profile",
                    onClick = onOpenPlayerDetails,
                    containerColor = MaterialTheme.colorScheme.surface,
                    iconTint = CrimsonRed,
                    testTag = "profile_header_edit_button"
                )
            }
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Avatar + identity block (clean, no duplicate box clutter)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val displayName = profile.legalName.ifBlank {
                            state.user?.email?.substringBefore("@").orEmpty().ifBlank { "Player" }
                        }
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(CrimsonRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = displayName.take(2).uppercase(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = IceWhite
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            if (profile.isVerified) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.Verified,
                                    contentDescription = "Verified Player",
                                    tint = CrimsonRed,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        val handleText = if (profile.username.isNotBlank()) "@${profile.username}" else state.user?.email.orEmpty()
                        Text(
                            text = "$handleText  •  Member since ${profile.memberSince}",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HyperSecondaryButton(
                            text = "Edit Profile",
                            onClick = onOpenPlayerDetails,
                            height = 40.dp,
                            testTag = "profile_edit_button"
                        )
                    }
                }

                // Balanced Stats Row
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp, horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            ProfileStat("Matches", "${profile.matchesPlayed}")
                            ProfileStat("Won", "${profile.tournamentsWon}")
                            ProfileStat("Earnings", "₹${profile.totalEarnings}")
                        }
                    }
                }

                // Current Ranking Row
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.EmojiEvents,
                                    contentDescription = null,
                                    tint = CrimsonRed,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Current Ranking",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "#${profile.currentRank} Overall",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = CrimsonRed
                            )
                        }
                    }
                }

                // Dynamic My Team Row:
                // - No Team: [Official Team Icon]  My Team  >  -> Team Page
                // - Has Team: [Actual Team Logo]  Team Name  > -> My Team Dashboard
                item {
                    val activeTeam = state.currentTeam
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .clickable(onClick = onOpenTeam)
                            .testTag("profile_my_team_row")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TeamLogoAvatar(
                                logoUri = activeTeam?.logoUri,
                                teamName = activeTeam?.name ?: "My Team",
                                size = 38.dp,
                                highlightBorder = activeTeam != null
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = activeTeam?.name ?: "My Team",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = if (activeTeam != null) "Open ${activeTeam.name}" else "Open Teams",
                                tint = HyperTheme.colors.mutedText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Navigation Links with circular leading icons
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            ProfileLinkRow(Icons.Filled.Badge, "Player Details", onOpenPlayerDetails, "profile_player_details_link")
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            ProfileLinkRow(Icons.Filled.Settings, "Settings", onOpenSettings, "profile_settings_link")
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            ProfileLinkRow(Icons.AutoMirrored.Filled.HelpOutline, "Help & Support", onOpenSupport, "profile_support_link")
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            ProfileLinkRow(Icons.Filled.Description, "Terms & Conditions", onOpenTerms, "profile_terms_link")
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            ProfileLinkRow(Icons.Filled.PrivacyTip, "Privacy Policy", onOpenPrivacy, "profile_privacy_link")
                        }
                    }
                }

                // Separate Capsule Log Out button
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    HyperSecondaryButton(
                        text = "Log Out",
                        leadingIcon = Icons.AutoMirrored.Filled.Logout,
                        onClick = { showLogoutDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "profile_logout_button"
                    )
                }
            }
        }
    }

    if (showLogoutDialog) {
        HyperConfirmDialog(
            title = "Log Out",
            message = "Are you sure you want to log out of Hyper eSports?",
            confirmText = "Log Out",
            onConfirm = {
                showLogoutDialog = false
                onLogoutConfirmed()
            },
            onDismiss = { showLogoutDialog = false }
        )
    }
}

@Composable
private fun ProfileStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = HyperTheme.colors.mutedText
        )
    }
}

@Composable
private fun ProfileLinkRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(20.dp)
        )
    }
}
