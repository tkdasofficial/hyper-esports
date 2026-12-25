package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.SportsEsports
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AppNotification
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationGroup
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperEmptyState
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite
import com.example.ui.viewmodel.HyperUiState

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
                HyperCircleIconButton(
                    icon = Icons.Filled.DoneAll,
                    contentDescription = "Mark All Read",
                    onClick = onMarkAllRead,
                    containerColor = MaterialTheme.colorScheme.surface,
                    iconTint = if (state.unreadNotificationsCount > 0) CrimsonRed else HyperTheme.colors.mutedText,
                    testTag = "notifications_mark_all_read"
                )
            }
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HyperCapsuleChip("All", selectedCategory == null, { selectedCategory = null })
                    NotificationCategory.entries.forEach { cat ->
                        HyperCapsuleChip(cat.label, selectedCategory == cat, { selectedCategory = cat })
                    }
                }

                if (filtered.isEmpty()) {
                    HyperEmptyState(
                        icon = Icons.Filled.NotificationsNone,
                        title = "You're all caught up",
                        description = "No notifications in this category yet."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (todayItems.isNotEmpty()) {
                            item {
                                Text(
                                    text = "TODAY",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = CrimsonRed,
                                    modifier = Modifier.padding(top = 2.dp, start = 4.dp)
                                )
                            }
                            items(todayItems, key = { it.id }) { notif ->
                                NotificationRow(notif = notif, onClick = { onMarkRead(notif.id) })
                            }
                        }

                        if (yesterdayItems.isNotEmpty()) {
                            item {
                                Text(
                                    text = "YESTERDAY",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = HyperTheme.colors.mutedText,
                                    modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                                )
                            }
                            items(yesterdayItems, key = { it.id }) { notif ->
                                NotificationRow(notif = notif, onClick = { onMarkRead(notif.id) })
                            }
                        }

                        item { Spacer(modifier = Modifier.height(14.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(
    notif: AppNotification,
    onClick: () -> Unit
) {
    val icon = when (notif.category) {
        NotificationCategory.MATCHES -> Icons.Filled.SportsEsports
        NotificationCategory.TEAM -> Icons.Filled.Groups
        NotificationCategory.WALLET -> Icons.Filled.AccountBalanceWallet
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = if (!notif.isRead) 2.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("notification_item_${notif.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (!notif.isRead) CrimsonRed else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = notif.category.label,
                    tint = if (!notif.isRead) IceWhite else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = notif.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (!notif.isRead) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    if (!notif.isRead) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(CrimsonRed)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = notif.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.mutedText
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = notif.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = HyperTheme.colors.mutedText
                )
            }
        }
    }
}
