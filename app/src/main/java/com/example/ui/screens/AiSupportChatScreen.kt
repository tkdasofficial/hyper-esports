package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ai.AiChatMessage
import com.example.data.ai.AiChatRole
import com.example.data.ai.AiTypingPhase
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MicroTagBadge
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import com.example.util.LocalPerformanceProfile

private val DEFAULT_STARTER_PROMPTS = listOf(
    "Slots & Joining",
    "Wallet & Winnings",
    "Match Format",
    "Team Setup",
    "Fair Play",
    "Human Support"
)

@Composable
fun AiSupportChatScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onOpenTickets: () -> Unit
) {
    val perf = LocalPerformanceProfile.current
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var showClearDialog by remember { mutableStateOf(false) }

    val messages = state.aiChatMessages
    val isBusy = state.aiTypingPhase != AiTypingPhase.IDLE
    val activeSuggestions = state.aiQuickSuggestions.ifEmpty { DEFAULT_STARTER_PROMPTS }

    // Scroll smoothly whenever a new message arrives, typing starts, or streamed text grows
    val scrollKey = "${messages.size}_${messages.lastOrNull()?.content?.length ?: 0}_${state.aiTypingPhase}"
    LaunchedEffect(scrollKey) {
        val totalItems = messages.size + (if (state.aiTypingPhase == AiTypingPhase.THINKING) 1 else 0)
        if (totalItems > 0) {
            if (perf.enableComplexAnimations) {
                listState.animateScrollToItem(totalItems - 1)
            } else {
                listState.scrollToItem(totalItems - 1)
            }
        }
    }

    val sendCurrent: () -> Unit = {
        val trimmed = inputText.trim()
        if (trimmed.isNotEmpty() && !isBusy) {
            inputText = ""
            onSendMessage(trimmed)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding()
    ) {
        HyperTopBar(
            title = "Support Assistant",
            showBack = true,
            onBackClick = onBack,
            rightContent = {
                IconButton(
                    onClick = { showClearDialog = true },
                    enabled = messages.isNotEmpty() && !isBusy,
                    modifier = Modifier.testTag("ai_chat_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = "New chat",
                        tint = if (messages.isNotEmpty() && !isBusy) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            HyperTheme.colors.mutedText.copy(alpha = 0.5f)
                        }
                    )
                }
            }
        )

        // Transparent mode notice strip (Firebase AI was declined)
        Surface(
            color = HyperTheme.colors.deepSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = HyperTheme.colors.supportingText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (state.aiChatUsingLocalCache) {
                            "Smart Keyword Help • Chat saved locally until backend sync runs."
                        } else {
                            "Smart Keyword Help • Ask any custom question to match the best answer."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = HyperTheme.colors.supportingText,
                        modifier = Modifier.weight(1f)
                    )
                    MicroTagBadge(text = "KEYWORD")
                }
                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
            }
        }

        // Chat Feed
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            when {
                state.isAiChatLoading && messages.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Loading support chat...",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )
                    }
                }

                messages.isEmpty() && state.aiTypingPhase == AiTypingPhase.IDLE -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(HyperTheme.colors.cardSurface)
                                .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SupportAgent,
                                contentDescription = "Support Assistant",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "How can we help?",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Ask about tournament slots, single-match format, wallet winnings, teams, or fair play rules.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            text = "Need a human agent? Submit a ticket",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClick = onOpenTickets)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("ai_chat_open_tickets_link")
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = messages,
                            key = { it.id },
                            contentType = { it.role }
                        ) { message ->
                            ChatMessageBubble(message = message)
                        }

                        if (state.aiTypingPhase == AiTypingPhase.THINKING) {
                            item(
                                key = "typing_indicator",
                                contentType = "typing_indicator"
                            ) {
                                TypingIndicatorBubble(animate = perf.enableComplexAnimations)
                            }
                        }
                    }
                }
            }
        }

        // Quick-help prompt chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            activeSuggestions.forEach { suggestion ->
                HyperCapsuleChip(
                    label = suggestion,
                    selected = false,
                    onClick = {
                        if (!isBusy) onSendMessage(suggestion)
                    },
                    testTag = "ai_chat_chip_${suggestion.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
                )
            }
        }

        // Composer Bar
        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(HyperTheme.colors.deepSurface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { if (it.length <= 1000) inputText = it },
                placeholder = {
                    Text(
                        text = if (isBusy) "Assistant is replying..." else "Ask about matches, slots, wallet...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HyperTheme.colors.mutedText
                    )
                },
                singleLine = false,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(onSend = { sendCurrent() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = HyperTheme.colors.subtleDivider,
                    focusedContainerColor = HyperTheme.colors.cardSurface,
                    unfocusedContainerColor = HyperTheme.colors.cardSurface,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_chat_input")
            )

            val canSend = inputText.trim().isNotEmpty() && !isBusy
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (canSend) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface)
                    .border(
                        1.dp,
                        if (canSend) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider,
                        CircleShape
                    )
                    .clickable(enabled = canSend, role = Role.Button, onClick = sendCurrent)
                    .testTag("ai_chat_send_button")
                    .semantics { contentDescription = "Send message" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send message",
                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.mutedText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = HyperTheme.colors.cardSurface,
            title = {
                Text(
                    text = "Start New Chat?",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This archives your current support conversation and starts a fresh chat.",
                    color = HyperTheme.colors.supportingText
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearChat()
                    },
                    modifier = Modifier.testTag("ai_chat_confirm_clear_button")
                ) {
                    Text("Start New", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel", color = HyperTheme.colors.mutedText)
                }
            }
        )
    }
}

@Composable
private fun ChatMessageBubble(message: AiChatMessage) {
    val isUser = message.role == AiChatRole.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp, end = 8.dp)
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(HyperTheme.colors.elevatedSurface)
                    .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.SupportAgent,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Column(
            modifier = Modifier.widthIn(max = 300.dp),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = if (isUser) 14.dp else 4.dp,
                    topEnd = if (isUser) 4.dp else 14.dp,
                    bottomStart = 14.dp,
                    bottomEnd = 14.dp
                ),
                color = if (isUser) MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface,
                border = if (isUser) null else BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
            ) {
                Text(
                    text = if (message.isStreaming) "${message.content}▍" else message.content,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isUser && !message.isStreaming) {
                    val label = if (!message.matchedTopic.isNullOrBlank()) {
                        message.matchedTopic.uppercase()
                    } else {
                        message.source.badgeLabel
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        ),
                        color = HyperTheme.colors.mutedText
                    )
                }
                if (message.createdAt.isNotBlank() && !message.isStreaming) {
                    Text(
                        text = message.createdAt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = HyperTheme.colors.mutedText
                    )
                }
            }
            if (!isUser && !message.isStreaming && message.matchedKeywords.isNotEmpty()) {
                Text(
                    text = "Matched: ${message.matchedKeywords.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = HyperTheme.colors.mutedText
                )
            }
        }
    }
}

@Composable
private fun TypingIndicatorBubble(animate: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_chat_typing_indicator")
            .semantics { contentDescription = "Assistant is typing" },
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(HyperTheme.colors.elevatedSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.SupportAgent,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp),
            color = HyperTheme.colors.cardSurface,
            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
        ) {
            if (animate) {
                val transition = rememberInfiniteTransition(label = "typing_dots")
                val d1 by transition.animateFloat(
                    initialValue = 0.25f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
                    label = "dot1"
                )
                val d2 by transition.animateFloat(
                    initialValue = 0.25f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(520, delayMillis = 160), RepeatMode.Reverse),
                    label = "dot2"
                )
                val d3 by transition.animateFloat(
                    initialValue = 0.25f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(520, delayMillis = 320), RepeatMode.Reverse),
                    label = "dot3"
                )
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TypingDot(alpha = d1)
                    TypingDot(alpha = d2)
                    TypingDot(alpha = d3)
                }
            } else {
                Text(
                    text = "Typing...",
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun TypingDot(alpha: Float) {
    Box(
        modifier = Modifier
            .size(7.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface)
    )
}
