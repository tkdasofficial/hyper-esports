package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MonogramAvatarTile
import com.example.ui.components.formatInr
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Profile screen matching the web blueprint:
 * - BackTopBar (`Profile`)
 * - Beveled Hero Card (monogram avatar, bold-italic IGN + verified icon,
 *   @username • copyable UID pill, legal name + member since, recessed 4-col stats strip)
 * - ACCOUNT & TOOLS grouped list (Player Details, Teams, Wallet w/ balance, Help & Support, Settings)
 */
@Composable
fun ProfileScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onOpenTeam: () -> Unit,
    onOpenPlayerDetails: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenTerms: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenWallet: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onLogoutConfirmed: () -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val profile = state.profile
    val activeTeam = state.currentTeam
    val displayIgn = profile.ign.ifBlank {
        profile.legalName.ifBlank { state.user?.email?.substringBefore("@").orEmpty().ifBlank { "Player" } }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HyperTopBar(title = "Profile", showBack = true, onBackClick = onBack)

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 900.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Beveled Player Hero Card
                    item {
                        ChamferedFrameSurface(
                            cutSize = 14.dp,
                            borderColor = HyperTheme.colors.subtleDivider,
                            containerColor = HyperTheme.colors.cardSurface
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    MonogramAvatarTile(
                                        label = displayIgn,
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
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = displayIgn,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.Black,
                                                    fontStyle = FontStyle.Italic,
                                                    fontSize = 20.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (profile.isVerified) {
                                                Icon(
                                                    imageVector = Icons.Filled.Verified,
                                                    contentDescription = "Verified Player",
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }

                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            val handle = if (profile.username.isNotBlank()) "@${profile.username}" else state.user?.email.orEmpty()
                                            Text(
                                                text = handle,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = HyperTheme.colors.supportingText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (profile.gameUid.isNotBlank()) {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(HyperTheme.colors.deepSurface)
                                                        .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(4.dp))
                                                        .clickable(role = Role.Button) {
                                                            clipboard.setText(AnnotatedString(profile.gameUid))
                                                            scope.launch {
                                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                                snackbarHostState.showSnackbar("UID copied: ${profile.gameUid}")
                                                            }
                                                        }
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "UID ${profile.gameUid}",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 9.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            fontFeatureSettings = "tnum"
                                                        ),
                                                        color = HyperTheme.colors.supportingText
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Filled.ContentCopy,
                                                        contentDescription = "Copy UID",
                                                        tint = HyperTheme.colors.mutedText,
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Text(
                                            text = buildString {
                                                if (profile.legalName.isNotBlank()) {
                                                    append(profile.legalName)
                                                    append(" • ")
                                                }
                                                append("Member since ${profile.memberSince}")
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = HyperTheme.colors.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // 4-Column Stats Footer Strip
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min)
                                        .background(HyperTheme.colors.deepSurface.copy(alpha = 0.85f))
                                ) {
                                    ProfileStatCell("RANK", if (profile.currentRank > 0) "#${profile.currentRank}" else "#—", Modifier.weight(1f))
                                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(HyperTheme.colors.subtleDivider))
                                    ProfileStatCell("MATCHES", "${profile.matchesPlayed}", Modifier.weight(1f))
                                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(HyperTheme.colors.subtleDivider))
                                    ProfileStatCell("WINS", "${profile.tournamentsWon}", Modifier.weight(1f))
                                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(HyperTheme.colors.subtleDivider))
                                    ProfileStatCell("EARNINGS", formatInr(profile.totalEarnings), Modifier.weight(1.2f))
                                }
                            }
                        }
                    }

                    // ACCOUNT & TOOLS grouped card
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HyperSectionLabel(title = "Account & Tools")
                            HyperGroupedCard {
                                ProfileToolRow(
                                    icon = Icons.Filled.Badge,
                                    title = "Player Details",
                                    subtitle = "Edit legal name, username, IGN & Free Fire UID",
                                    onClick = onOpenPlayerDetails,
                                    testTag = "profile_player_details_link"
                                )
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                ProfileToolRow(
                                    icon = Icons.Filled.Groups,
                                    title = activeTeam?.let { "My Team · ${it.name}" } ?: "Teams",
                                    subtitle = activeTeam?.let { "${it.code} • ${it.memberCount}/$MAX_TEAM_MEMBERS members" }
                                        ?: "Browse squads, join by code, or create your team",
                                    meta = activeTeam?.let { "${it.memberCount}/$MAX_TEAM_MEMBERS" },
                                    onClick = onOpenTeam,
                                    testTag = "profile_my_team_row"
                                )
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                ProfileToolRow(
                                    icon = Icons.Filled.AccountBalanceWallet,
                                    title = "Wallet",
                                    subtitle = "Deposit ${formatInr(state.wallet.depositBalance)} • Winnings ${formatInr(state.wallet.winningBalance)}",
                                    meta = formatInr(state.wallet.totalBalance),
                                    onClick = onOpenWallet,
                                    testTag = "profile_wallet_link"
                                )
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                ProfileToolRow(
                                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                                    title = "Help & Support",
                                    subtitle = "FAQs and raise a support ticket",
                                    onClick = onOpenSupport,
                                    testTag = "profile_support_link"
                                )
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                ProfileToolRow(
                                    icon = Icons.Filled.Settings,
                                    title = "Settings",
                                    subtitle = "Appearance, notifications, security & logout",
                                    onClick = onOpenSettings,
                                    testTag = "profile_settings_link"
                                )
                            }
                        }
                    }

                    // Keep terms/privacy references available without cluttering top tools
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Terms & Conditions",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperTheme.colors.mutedText,
                                modifier = Modifier
                                    .clickable { onOpenTerms() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("profile_terms_link")
                            )
                            Text("•", color = HyperTheme.colors.subtleDivider, style = MaterialTheme.typography.labelSmall)
                            Text(
                                text = "Privacy Policy",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperTheme.colors.mutedText,
                                modifier = Modifier
                                    .clickable { onOpenPrivacy() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("profile_privacy_link")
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
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun ProfileStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            ),
            color = HyperTheme.colors.mutedText,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ProfileToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
    meta: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(HyperTheme.colors.deepSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(17.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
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
        if (!meta.isNullOrBlank()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HyperTheme.colors.mutedText,
            modifier = Modifier.size(18.dp)
        )
    }
}
