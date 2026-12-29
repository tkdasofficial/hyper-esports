package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.DsuFilterCatalog
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.model.AppNotification
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationGroup
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperSectionLabel
import com.example.ui.components.HyperTopBar
import com.example.ui.components.NotificationsListSkeleton
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState

/**
 * Notifications screen matching the web blueprint (`r20-mob-notifications.png`):
 * - BackTopBar (`Notifications`, right `Mark all read` pill)
 * - Compact category filter chips (`All`, `Matches`, `Team`, `Wallet`)
 * - TODAY / YESTERDAY grouped cards with white left-bar accent on unread items
 */
@Composable
fun NotificationsScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf<NotificationCategory?>(null) }

    val filtered = remember(state.notifications, selectedCategory) {
        if (selectedCategory == null) state.notifications
        else state.notifications.filter { it.category == selectedCategory }
    }
    val todayItems = filtered.filter { it.group == NotificationGroup.TODAY }
    val yesterdayItems = filtered.filter { it.group == NotificationGroup.YESTERDAY }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(
            title = "Notifications",
            showBack = true,
            onBackClick = onBack,
            rightContent = {
                AnimatedVisibility(
                    visible = state.unreadNotificationsCount > 0,
                    enter = scaleIn(initialScale = 0.85f, animationSpec = tween(180)) + fadeIn(tween(150)),
                    exit = scaleOut(targetScale = 0.85f, animationSpec = tween(140)) + fadeOut(tween(120))
                ) {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(HyperTheme.colors.cardSurface)
                            .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape)
                            .clickable(role = Role.Button, onClick = onMarkAllRead)
                            .padding(horizontal = 12.dp)
                            .testTag("notifications_mark_all_read"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DoneAll,
                            contentDescription = "Mark all read",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Mark all read",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 900.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    val dsu = LocalDsuRuntime.current
                    val notifGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_NOTIFICATIONS_CATEGORY)
                    val notifOptions = remember(notifGroup, dsu.context.appVersionCode) {
                        notifGroup.visibleOptions(dsu.context.appVersionCode)
                    }
                    if (notifGroup.isVisible && notifOptions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            notifOptions.forEach { opt ->
                                val cat = if (opt.rule.all) null else opt.rule.toNotificationCategoryOrNull()
                                if (opt.rule.all || cat != null) {
                                    HyperCapsuleChip(
                                        label = opt.displayLabel(dsu.context.localeCode),
                                        selected = selectedCategory == cat,
                                        onClick = {
                                            if (notifGroup.isEnabled && opt.isEnabled) selectedCategory = cat
                                        },
                                        testTag = "notifications_filter_${opt.optionId.lowercase()}"
                                    )
                                }
                            }
                        }
                    }
                }

                if (filtered.isEmpty() && (!state.isCoreLoaded || state.isNotificationsLoading)) {
                    item(key = "notifications_skeleton") {
                        NotificationsListSkeleton(
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                fadeOutSpec = tween(140)
                            )
                        )
                    }
                } else if (filtered.isEmpty()) {
                    item(key = "notifications_empty") {
                        HyperEmptyState(
                            icon = Icons.Filled.NotificationsNone,
                            title = "All Caught Up",
                            description = if (selectedCategory == null) {
                                "Match updates, room credentials, wallet alerts, and team invites will show here."
                            } else {
                                "No notifications match the selected category right now."
                            },
                            actionLabel = if (selectedCategory != null) "Show All" else null,
                            onActionClick = if (selectedCategory != null) { { selectedCategory = null } } else null,
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .animateItem(
                                    fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS),
                                    fadeOutSpec = tween(140)
                                )
                        )
                    }
                } else {
                    if (todayItems.isNotEmpty()) {
                        item(key = "notifications_today") {
                            Box(modifier = Modifier.animateItem(fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS), fadeOutSpec = tween(140))) {
                                NotificationGroupSection(
                                    title = "TODAY",
                                    items = todayItems,
                                    onMarkRead = onMarkRead
                                )
                            }
                        }
                    }
                    if (yesterdayItems.isNotEmpty()) {
                        item(key = "notifications_yesterday") {
                            Box(modifier = Modifier.animateItem(fadeInSpec = tween(HyperMotion.CONTENT_SWAP_MS), fadeOutSpec = tween(140))) {
                                NotificationGroupSection(
                                    title = "YESTERDAY",
                                    items = yesterdayItems,
                                    onMarkRead = onMarkRead
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationGroupSection(
    title: String,
    items: List<AppNotification>,
    onMarkRead: (String) -> Unit
) {
    val unreadCount = items.count { !it.isRead }
    Column(
        modifier = Modifier.padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HyperSectionLabel(
            title = title,
            meta = if (unreadCount > 0) "$unreadCount new" else "${items.size} ${if (items.size == 1) "alert" else "alerts"}",
            metaHighlight = unreadCount > 0
        )
        HyperGroupedCard {
            items.forEachIndexed { idx, notif ->
                NotificationBlueprintRow(notif = notif, onClick = { onMarkRead(notif.id) })
                if (idx < items.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                }
            }
        }
    }
}

@Composable
private fun NotificationBlueprintRow(
    notif: AppNotification,
    onClick: () -> Unit
) {
    val icon = when (notif.category) {
        NotificationCategory.MATCHES -> Icons.Filled.SportsEsports
        NotificationCategory.TEAM -> Icons.Filled.Groups
        NotificationCategory.WALLET -> Icons.Filled.AccountBalanceWallet
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(if (!notif.isRead) HyperTheme.colors.elevatedSurface.copy(alpha = 0.65f) else Color.Transparent)
            .clickable(onClick = onClick)
            .testTag("notification_item_${notif.id}")
    ) {
        if (!notif.isRead) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (!notif.isRead) 11.5.dp else 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (!notif.isRead) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f) else HyperTheme.colors.deepSurface)
                    .border(
                        1.dp,
                        if (!notif.isRead) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f) else HyperTheme.colors.subtleDivider,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = notif.category.label,
                    tint = if (!notif.isRead) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText,
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = notif.title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        ),
                        color = if (!notif.isRead) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.supportingText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = notif.timestamp,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = HyperTheme.colors.mutedText,
                            maxLines = 1
                        )
                        if (!notif.isRead) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
                Text(
                    text = notif.description,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = HyperTheme.colors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
