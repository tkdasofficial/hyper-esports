package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import com.example.data.model.AppearanceMode
import com.example.data.model.NotificationPreferences
import com.example.data.model.SecurityPreferences
import com.example.reminders.DevicePowerSettingsHelper
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperSwitch
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Settings screen matching the web blueprint:
 * - Beveled APPEARANCE selector (`System`, `Light`, `Dark`)
 * - Grouped NOTIFICATIONS toggles with blueprint monochrome switches
 * - Grouped SECURITY toggles
 * - ACCOUNT & LEGAL links + Delete Account request + Log Out button
 */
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
    onLogoutConfirmed: () -> Unit,
    onRequestAccountDeletion: suspend (String?, () -> Unit) -> Result<String> = { _, _ ->
        Result.failure(IllegalStateException("Account deletion unavailable."))
    }
) {
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var systemNotificationsEnabled by remember {
        mutableStateOf(DevicePowerSettingsHelper.areNotificationsEnabled(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                systemNotificationsEnabled = DevicePowerSettingsHelper.areNotificationsEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
                    .widthIn(max = 900.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Beveled Appearance Selector (System / Light / Dark)
                item {
                    ChamferedFrameSurface(
                        cutSize = 14.dp,
                        borderColor = HyperTheme.colors.subtleDivider,
                        containerColor = HyperTheme.colors.cardSurface
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column {
                                Text(
                                    text = "APPEARANCE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.4.sp
                                    ),
                                    color = HyperTheme.colors.mutedText
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Theme Mode",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .background(HyperTheme.colors.deepSurface)
                                    .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf(
                                    Triple(AppearanceMode.SYSTEM, "System", Icons.Filled.BrightnessAuto),
                                    Triple(AppearanceMode.LIGHT, "Light", Icons.Filled.LightMode),
                                    Triple(AppearanceMode.DARK, "Dark", Icons.Filled.DarkMode)
                                ).forEach { (mode, label, icon) ->
                                    val isSelected = state.appearanceMode == mode
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary
                                                else androidx.compose.ui.graphics.Color.Transparent
                                            )
                                            .clickable(role = Role.RadioButton) { onSelectAppearance(mode) }
                                            .semantics { selected = isSelected }
                                            .testTag("theme_mode_${mode.name.lowercase()}"),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else HyperTheme.colors.mutedText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.Black else FontWeight.SemiBold,
                                                letterSpacing = 0.2.sp
                                            ),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else HyperTheme.colors.supportingText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Notification Toggles
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HyperSectionLabel(title = "Notifications")
                        HyperGroupedCard {
                            SettingsBlueprintToggleRow(
                                title = "Match Reminders",
                                subtitle = "Upcoming match countdown alerts",
                                checked = state.notificationPrefs.matchReminders,
                                onCheckedChange = {
                                    onUpdateNotificationPrefs(state.notificationPrefs.copy(matchReminders = it))
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintToggleRow(
                                title = "Room Credentials",
                                subtitle = "Notify when ID & password drop",
                                checked = state.notificationPrefs.roomCredentials,
                                onCheckedChange = {
                                    onUpdateNotificationPrefs(state.notificationPrefs.copy(roomCredentials = it))
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintToggleRow(
                                title = "Wallet & Payout Alerts",
                                subtitle = "Deposits, entries, and payouts",
                                checked = state.notificationPrefs.walletAlerts,
                                onCheckedChange = {
                                    onUpdateNotificationPrefs(state.notificationPrefs.copy(walletAlerts = it))
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintToggleRow(
                                title = "Team Invitations",
                                subtitle = "Squad invites and join updates",
                                checked = state.notificationPrefs.teamInvites,
                                onCheckedChange = {
                                    onUpdateNotificationPrefs(state.notificationPrefs.copy(teamInvites = it))
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintToggleRow(
                                title = "Cloud Announcements",
                                subtitle = "Official updates from Hyper eSports",
                                checked = state.notificationPrefs.cloudAnnouncements,
                                onCheckedChange = {
                                    onUpdateNotificationPrefs(state.notificationPrefs.copy(cloudAnnouncements = it))
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintNavRow(
                                icon = Icons.Filled.NotificationsActive,
                                label = if (systemNotificationsEnabled) {
                                    "System Notifications (On)"
                                } else {
                                    "Enable System Notifications"
                                },
                                onClick = { DevicePowerSettingsHelper.openAppNotificationSettings(context) }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintNavRow(
                                icon = Icons.Filled.BatterySaver,
                                label = "Battery & Autostart Setup",
                                onClick = { DevicePowerSettingsHelper.openRecommendedPowerSettings(context) }
                            )
                        }
                    }
                }

                // Security Toggles
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HyperSectionLabel(title = "Security")
                        HyperGroupedCard {
                            SettingsBlueprintToggleRow(
                                title = "Login Alerts",
                                subtitle = "Notify on new device sign-in",
                                checked = state.securityPrefs.loginAlerts,
                                onCheckedChange = {
                                    onUpdateSecurityPrefs(state.securityPrefs.copy(loginAlerts = it))
                                }
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintToggleRow(
                                title = "Confirm Withdrawals",
                                subtitle = "Extra prompt before payouts",
                                checked = state.securityPrefs.confirmWithdrawals,
                                onCheckedChange = {
                                    onUpdateSecurityPrefs(state.securityPrefs.copy(confirmWithdrawals = it))
                                }
                            )
                        }
                    }
                }

                // Account & Legal
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HyperSectionLabel(title = "Account & Legal")
                        HyperGroupedCard {
                            SettingsBlueprintNavRow(Icons.Filled.Badge, "Edit Player Details", onOpenPlayerDetails)
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintNavRow(
                                icon = Icons.AutoMirrored.Filled.HelpOutline,
                                label = "Support Assistant",
                                subtitle = "Help & support chat, payment issues & bugs",
                                onClick = onOpenSupport
                            )
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintNavRow(Icons.Filled.Description, "Terms & Conditions", onOpenTerms)
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintNavRow(Icons.Filled.PrivacyTip, "Privacy Policy", onOpenPrivacy)
                            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            SettingsBlueprintNavRow(
                                icon = Icons.Filled.DeleteForever,
                                label = "Request Account Deletion",
                                subtitle = "Remove profile data after 30 days (ledger retained)",
                                onClick = { if (!isDeletingAccount) showDeleteAccountDialog = true },
                                modifier = Modifier.testTag("settings_delete_account_button")
                            )
                        }
                    }
                }

                // Log Out Button
                item {
                    Surface(
                        onClick = { showLogoutDialog = true },
                        shape = CircleShape,
                        color = HyperTheme.colors.cardSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_logout_button")
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = "LOG OUT",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.8.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
            )
        }
    }

    if (showLogoutDialog) {
        HyperConfirmDialog(
            title = "Confirm Log Out",
            message = "Are you sure you want to log out of Hyper eSports? You can sign back in anytime.",
            confirmText = "Log Out",
            onConfirm = {
                showLogoutDialog = false
                onLogoutConfirmed()
            },
            onDismiss = { showLogoutDialog = false }
        )
    }

    if (showDeleteAccountDialog) {
        HyperConfirmDialog(
            title = "Request Account Deletion",
            message = "Your account will be marked for deletion and signed out. Personal profile data is scheduled for removal/anonymization after 30 days. Financial and legal transaction records are securely retained as required by law. Active tournaments, pending orders, or withdrawals must be completed first.",
            confirmText = if (isDeletingAccount) "Submitting..." else "Request Deletion",
            onConfirm = {
                if (isDeletingAccount) return@HyperConfirmDialog
                showDeleteAccountDialog = false
                isDeletingAccount = true
                scope.launch {
                    val result = onRequestAccountDeletion("User requested via Settings") {
                        onLogoutConfirmed()
                    }
                    isDeletingAccount = false
                    result.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            err.message ?: "Could not submit account deletion request."
                        )
                    }
                }
            },
            onDismiss = { showDeleteAccountDialog = false }
        )
    }
}

@Composable
private fun SettingsBlueprintToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = HyperTheme.colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HyperSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            label = title
        )
    }
}

@Composable
private fun SettingsBlueprintNavRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(if (subtitle != null) 62.dp else 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(HyperTheme.colors.deepSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = HyperTheme.colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(18.dp)
        )
    }
}
