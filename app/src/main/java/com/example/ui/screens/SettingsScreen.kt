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
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import com.example.data.model.AppearanceMode
import com.example.data.model.NotificationPreferences
import com.example.data.model.SecurityPreferences
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperSecondaryButton
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState

@Composable
fun SettingsScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onSelectAppearance: (AppearanceMode) -> Unit,
    onUpdateNotificationPrefs: (NotificationPreferences) -> Unit,
    onUpdateSecurityPrefs: (SecurityPreferences) -> Unit,
    onOpenPlayerDetails: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onLogoutConfirmed: () -> Unit
) {
    var showLogoutDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(title = "Settings", showBack = true, onBackClick = onBack)

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Appearance
                item {
                    SettingsSectionTitle("Appearance")
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            AppearanceMode.entries.forEachIndexed { index, mode ->
                                val icon = when (mode) {
                                    AppearanceMode.SYSTEM -> Icons.Filled.SettingsBrightness
                                    AppearanceMode.LIGHT -> Icons.Filled.LightMode
                                    AppearanceMode.DARK -> Icons.Filled.DarkMode
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .clickable { onSelectAppearance(mode) }
                                        .padding(horizontal = 14.dp)
                                        .testTag("appearance_${mode.name.lowercase()}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    LeadingCircleIcon(icon)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    RadioButton(
                                        selected = state.appearanceMode == mode,
                                        onClick = { onSelectAppearance(mode) },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = CrimsonRed,
                                            unselectedColor = HyperTheme.colors.mutedText
                                        )
                                    )
                                }
                                if (index < AppearanceMode.entries.lastIndex) {
                                    HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                                }
                            }
                        }
                    }
                }

                // Account
                item {
                    SettingsSectionTitle("Account")
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        SettingsNavRow(Icons.Filled.Badge, "Account Settings", onOpenPlayerDetails)
                    }
                }

                // Notifications
                item {
                    SettingsSectionTitle("Notification Preferences")
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            SettingsToggleRow(Icons.Filled.Notifications, "Match Reminders", state.notificationPrefs.matchReminders) {
                                onUpdateNotificationPrefs(state.notificationPrefs.copy(matchReminders = it))
                            }
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            SettingsToggleRow(Icons.Filled.Notifications, "Room Credentials", state.notificationPrefs.roomCredentials) {
                                onUpdateNotificationPrefs(state.notificationPrefs.copy(roomCredentials = it))
                            }
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            SettingsToggleRow(Icons.Filled.Notifications, "Wallet Updates", state.notificationPrefs.walletAlerts) {
                                onUpdateNotificationPrefs(state.notificationPrefs.copy(walletAlerts = it))
                            }
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            SettingsToggleRow(Icons.Filled.Notifications, "Team Activity", state.notificationPrefs.teamInvites) {
                                onUpdateNotificationPrefs(state.notificationPrefs.copy(teamInvites = it))
                            }
                        }
                    }
                }

                // Security
                item {
                    SettingsSectionTitle("Security")
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            SettingsToggleRow(Icons.Filled.Security, "Sign-In Alerts", state.securityPrefs.loginAlerts) {
                                onUpdateSecurityPrefs(state.securityPrefs.copy(loginAlerts = it))
                            }
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            SettingsToggleRow(Icons.Filled.Security, "Confirm Withdrawals", state.securityPrefs.confirmWithdrawals) {
                                onUpdateSecurityPrefs(state.securityPrefs.copy(confirmWithdrawals = it))
                            }
                        }
                    }
                }

                // Support & Legal
                item {
                    SettingsSectionTitle("Support & Legal")
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Column {
                            SettingsNavRow(Icons.AutoMirrored.Filled.HelpOutline, "Help & Support", onOpenSupport)
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            SettingsNavRow(Icons.Filled.Description, "Terms & Conditions", onOpenTerms)
                            HorizontalDivider(thickness = 0.75.dp, color = HyperTheme.colors.subtleDivider)
                            SettingsNavRow(Icons.Filled.PrivacyTip, "Privacy Policy", onOpenPrivacy)
                        }
                    }
                }

                // Log Out
                item {
                    HyperSecondaryButton(
                        text = "Log Out",
                        leadingIcon = Icons.AutoMirrored.Filled.Logout,
                        onClick = { showLogoutDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "settings_logout_button"
                    )
                }
            }
        }
    }

    if (showLogoutDialog) {
        HyperConfirmDialog(
            title = "Log Out",
            message = "Are you sure you want to log out?",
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
private fun LeadingCircleIcon(icon: ImageVector) {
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
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = HyperTheme.colors.mutedText,
        modifier = Modifier.padding(start = 6.dp)
    )
}

@Composable
private fun SettingsNavRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeadingCircleIcon(icon)
        Spacer(modifier = Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeadingCircleIcon(icon)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = IceWhite,
                checkedTrackColor = CrimsonRed,
                uncheckedThumbColor = HyperTheme.colors.mutedText,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}
