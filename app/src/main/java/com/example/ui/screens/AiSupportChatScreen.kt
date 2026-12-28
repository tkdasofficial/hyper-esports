package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.data.ai.AiChatMessage
import com.example.data.ai.AiChatRole
import com.example.data.ai.AiTypingPhase
import com.example.data.ai.SupportActionCard
import com.example.data.ai.SupportFormType
import com.example.data.dsu.DsuBlock
import com.example.data.model.SupportTicket
import com.example.data.payment.EvidenceSubmissionResult
import com.example.data.payment.EvidenceValidationResult
import com.example.data.payment.IncomingEvidenceItem
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.ui.components.HyperTopBar
import com.example.ui.components.SafeMarkdownParser
import com.example.ui.components.SafeMarkdownText
import com.example.ui.dsu.DynamicEnvelopeView
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import com.example.util.LocalPerformanceProfile
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private data class StarterCardSpec(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val prompt: String
)

private val SUPPORT_STARTER_CARDS = listOf(
    StarterCardSpec(
        icon = Icons.Filled.ReceiptLong,
        title = "Payments & Orders",
        subtitle = "Expired order or receipt review",
        prompt = "My payment order expired after I paid"
    ),
    StarterCardSpec(
        icon = Icons.Filled.SportsEsports,
        title = "Matches & Slots",
        subtitle = "Joining, rules & room details",
        prompt = "How do tournament slots and joining work?"
    ),
    StarterCardSpec(
        icon = Icons.Filled.AccountBalanceWallet,
        title = "Wallet & Payouts",
        subtitle = "Deposits, balance & withdrawals",
        prompt = "Tell me about wallet deposits and withdrawals"
    ),
    StarterCardSpec(
        icon = Icons.Outlined.SupportAgent,
        title = "Human Support",
        subtitle = "Request a support or bug form",
        prompt = "I need to submit a support request"
    )
)

/**
 * Redesigned ChatGPT / Gemini-style Support Assistant screen in Obsidian Monochrome.
 *
 * Preserves all H-SPVRS & Support Assistant contracts:
 * - Top header: Back | "Support Assistant" | Bug icon
 * - Bottom floating pill composer: (+) PNG/JPG/JPEG < 1 MB Photo Picker | input | Send
 * - Strictly backend keyword & help-text-line matching (zero real AI/LLM APIs)
 * - Assistant-triggered inline forms only (SUPPORT_TICKET, BUG_REPORT, PAYMENT_EVIDENCE_REVIEW)
 */
@Composable
fun AiSupportChatScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onSendMessage: (text: String, attachment: IncomingEvidenceItem?) -> Unit,
    onSubmitTicket: suspend (subject: String, category: String, message: String) -> Result<SupportTicket>,
    onSubmitBugReport: suspend (
        title: String,
        description: String,
        steps: String?,
        attachment: IncomingEvidenceItem?
    ) -> Result<String>,
    onSubmitExpiredEvidence: suspend (
        order: PaymentOrder,
        evidenceItem: IncomingEvidenceItem,
        utr: String?,
        message: String?
    ) -> Result<EvidenceSubmissionResult>,
    onMarkFormSubmitted: (messageId: String) -> Unit,
    onNavigateRoute: (route: String) -> Unit = {},
    onSubmitFeedback: (messageId: String, rating: Int) -> Unit = { _, _ -> },
    onClearChat: () -> Unit = {},
    onJoinMatch: suspend (matchId: String) -> Result<String> = { Result.failure(IllegalStateException("Unavailable")) },
    onUpdatePassword: suspend (newPassword: String) -> Result<Unit> = { Result.failure(IllegalStateException("Unavailable")) },
    onDraftChanged: (String) -> Unit = {},
    onSaveScrollPosition: (index: Int, offset: Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val perf = LocalPerformanceProfile.current
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = state.aiChatScrollIndex,
        initialFirstVisibleItemScrollOffset = state.aiChatScrollOffset
    )
    val snackbarHostState = remember { SnackbarHostState() }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val dsuConfig = state.dsuConfig
    // Preserve live backend feature flag key "dus_enabled" for compatibility
    val dsuEnabled = dsuConfig.isFlagEnabled("dus_enabled", true)
    val inlineFeedbackEnabled = dsuConfig.isFlagEnabled("inline_feedback", true)
    val actionCardsEnabled = dsuConfig.isFlagEnabled("action_cards", true)
    val inputText = state.aiChatDraft
    var attachedImage by remember { mutableStateOf<IncomingEvidenceItem?>(null) }
    var showBugReportSheet by remember { mutableStateOf(false) }
    var showClearChatDialog by remember { mutableStateOf(false) }

    val messages = state.aiChatMessages
    val isBusy = state.aiTypingPhase != AiTypingPhase.IDLE
    val activeSuggestions = remember(
        state.aiQuickSuggestions,
        dsuConfig.starterPrompts,
        state.supportBootstrap.starterPrompts
    ) {
        state.aiQuickSuggestions
            .ifEmpty { dsuConfig.starterPrompts }
            .ifEmpty { state.supportBootstrap.starterPrompts }
    }
    val starterCards = remember(dsuConfig.starterCards) {
        if (dsuConfig.starterCards.isNotEmpty()) {
            dsuConfig.starterCards.mapIndexed { idx, card ->
                StarterCardSpec(
                    icon = when (idx % 4) {
                        0 -> Icons.Filled.ReceiptLong
                        1 -> Icons.Filled.SportsEsports
                        2 -> Icons.Filled.AccountBalanceWallet
                        else -> Icons.Outlined.SupportAgent
                    },
                    title = card.title,
                    subtitle = card.subtitle,
                    prompt = card.prompt
                )
            }
        } else {
            SUPPORT_STARTER_CARDS
        }
    }
    val eligibleExpiredOrders = remember(state.paymentOrders) {
        state.paymentOrders.filter { it.status == PaymentOrderStatus.EXPIRED }
    }

    val playerGreetingName = remember(state.profile.ign, state.profile.legalName, state.profile.username) {
        state.profile.ign.ifBlank {
            state.profile.legalName.substringBefore(" ").ifBlank {
                state.profile.username.ifBlank { "Player" }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onSaveScrollPosition(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset
            )
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            messages.isNotEmpty() && listState.canScrollForward
        }
    }

    // Zero-permission Photo Picker strictly enforcing PNG/JPG/JPEG and < 1 MB
    val chatImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (
                val res = PaymentEvidenceStorage.ingestFromUri(
                    context = context,
                    uri = uri,
                    maxBytes = PaymentEvidenceStorage.MAX_SUPPORT_IMAGE_BYTES,
                    allowedMimes = PaymentEvidenceStorage.SUPPORT_ALLOWED_MIMES
                )
            ) {
                is EvidenceValidationResult.Valid -> {
                    attachedImage?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
                    attachedImage = res.item
                }
                is EvidenceValidationResult.Invalid -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(res.reason)
                }
            }
        }
    }

    // Track previous message count/state so returning via Back preserves saved scroll position
    var hasInitializedScrollKey by remember { mutableStateOf(false) }
    var lastObservedMessageCount by remember { mutableStateOf(messages.size) }
    val scrollKey = "${messages.size}_${messages.lastOrNull()?.content?.length ?: 0}_${state.aiTypingPhase}"
    LaunchedEffect(scrollKey) {
        val totalItems = messages.size + (if (state.aiTypingPhase == AiTypingPhase.THINKING) 1 else 0)
        val newMessageAdded = messages.size > lastObservedMessageCount
        val activelyStreaming = state.aiTypingPhase != AiTypingPhase.IDLE
        if (!hasInitializedScrollKey) {
            hasInitializedScrollKey = true
            lastObservedMessageCount = messages.size
            // Only jump to bottom on first open if there is no saved scroll offset
            if (state.aiChatScrollIndex == 0 && state.aiChatScrollOffset == 0 && totalItems > 0 && !state.aiChatSessionLoaded) {
                listState.scrollToItem(totalItems - 1)
            }
            return@LaunchedEffect
        }
        lastObservedMessageCount = messages.size
        if (totalItems > 0 && (newMessageAdded || activelyStreaming)) {
            if (perf.enableComplexAnimations) {
                listState.animateScrollToItem(totalItems - 1)
            } else {
                listState.scrollToItem(totalItems - 1)
            }
        }
    }

    val sendCurrent: () -> Unit = {
        val trimmed = inputText.trim()
        val img = attachedImage
        if ((trimmed.isNotEmpty() || img != null) && !isBusy) {
            onDraftChanged("")
            attachedImage = null
            onSendMessage(trimmed.ifBlank { "Attached screenshot" }, img)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header: Left = Back | Center = "Support Assistant" | Right = Clear Chat, Bug icon
            HyperTopBar(
                title = dsuConfig.assistantTitle.ifBlank { "Support Assistant" },
                showBack = true,
                onBackClick = onBack,
                rightContent = {
                    val canClear = !isBusy && messages.isNotEmpty()
                    IconButton(
                        onClick = { showClearChatDialog = true },
                        enabled = canClear,
                        modifier = Modifier.testTag("support_clear_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = "Clear recent chat",
                            tint = if (canClear) MaterialTheme.colorScheme.onSurface
                            else HyperTheme.colors.mutedText.copy(alpha = 0.4f)
                        )
                    }
                    IconButton(
                        onClick = { showBugReportSheet = true },
                        modifier = Modifier.testTag("support_bug_report_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = "Report a bug",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )

            // Main Conversation Viewport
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
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onSurface,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = "Starting Support Assistant...",
                                style = MaterialTheme.typography.bodySmall,
                                color = HyperTheme.colors.mutedText
                            )
                        }
                    }

                    messages.isEmpty() && state.aiTypingPhase == AiTypingPhase.IDLE -> {
                        SupportWelcomeCanvas(
                            playerName = playerGreetingName,
                            welcomeSubtitle = dsuConfig.welcomeSubtitle,
                            starterCards = starterCards,
                            channels = state.supportBootstrap.channels.map { "${it.label}: ${it.value}" },
                            onPromptClick = { prompt ->
                                if (!isBusy) onSendMessage(prompt, null)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 680.dp)
                        )
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            items(
                                items = messages,
                                key = { it.id },
                                contentType = { "${it.role}_${it.triggerFormType}" }
                            ) { message ->
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (message.role == AiChatRole.USER) {
                                        UserPromptBubble(message = message)
                                    } else {
                                        AssistantProseTurn(
                                            message = message,
                                            dsuEnabled = dsuEnabled,
                                            isAuthenticated = state.isAuthenticated,
                                            inlineFeedbackEnabled = inlineFeedbackEnabled,
                                            actionCardsEnabled = actionCardsEnabled,
                                            onCopy = {
                                                clipboard.setText(AnnotatedString(SafeMarkdownParser.toPlainText(message.content)))
                                                scope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar("Copied response")
                                                }
                                            },
                                            onActionClick = { card -> onNavigateRoute(card.route) },
                                            onNavigateRoute = onNavigateRoute,
                                            onJoinMatch = onJoinMatch,
                                            onUpdatePassword = onUpdatePassword,
                                            onToast = { toast ->
                                                scope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(toast)
                                                }
                                            },
                                            onFeedback = { rating ->
                                                onSubmitFeedback(message.id, rating)
                                                scope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(
                                                        if (rating == 1) "Thanks for the feedback"
                                                        else "Feedback noted — we'll improve this answer"
                                                    )
                                                }
                                            }
                                        )
                                    }

                                    if (!message.isStreaming &&
                                        message.role == AiChatRole.ASSISTANT &&
                                        message.triggerFormType != SupportFormType.NONE
                                    ) {
                                        Box(modifier = Modifier.padding(start = 38.dp)) {
                                            when (message.triggerFormType) {
                                                SupportFormType.SUPPORT_TICKET -> InlineSupportTicketCard(
                                                    submitted = message.isFormSubmitted,
                                                    onSubmit = onSubmitTicket,
                                                    onSubmitted = { toast ->
                                                        onMarkFormSubmitted(message.id)
                                                        scope.launch { snackbarHostState.showSnackbar(toast) }
                                                    }
                                                )
                                                SupportFormType.BUG_REPORT -> InlineBugReportCard(
                                                    submitted = message.isFormSubmitted,
                                                    onSubmit = onSubmitBugReport,
                                                    onSubmitted = { toast ->
                                                        onMarkFormSubmitted(message.id)
                                                        scope.launch { snackbarHostState.showSnackbar(toast) }
                                                    }
                                                )
                                                SupportFormType.PAYMENT_EVIDENCE_REVIEW -> InlinePaymentEvidenceReviewCard(
                                                    eligibleExpiredOrders = eligibleExpiredOrders,
                                                    preselectedOrderId = state.pendingSupportOrderId,
                                                    submitted = message.isFormSubmitted,
                                                    onSubmit = onSubmitExpiredEvidence,
                                                    onSubmitted = { toast ->
                                                        onMarkFormSubmitted(message.id)
                                                        scope.launch { snackbarHostState.showSnackbar(toast) }
                                                    }
                                                )
                                                SupportFormType.NONE -> Unit
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.aiTypingPhase == AiTypingPhase.THINKING) {
                                item(
                                    key = "typing_indicator",
                                    contentType = "typing_indicator"
                                ) {
                                    AssistantThinkingTurn(animate = perf.enableComplexAnimations)
                                }
                            }
                        }
                    }
                }

                // Floating Scroll-to-Bottom Pill (ChatGPT/Gemini style)
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.85f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.85f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                ) {
                    Surface(
                        onClick = {
                            scope.launch {
                                val target = (messages.size - 1).coerceAtLeast(0)
                                listState.animateScrollToItem(target)
                            }
                        },
                        shape = CircleShape,
                        color = HyperTheme.colors.elevatedSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                        shadowElevation = 4.dp,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Scroll to latest message",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // Follow-up Suggestion Pills (only when conversation is active)
            if (messages.isNotEmpty() && activeSuggestions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp)
                        .align(Alignment.CenterHorizontally)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    activeSuggestions.forEach { suggestion ->
                        Surface(
                            onClick = { if (!isBusy) onSendMessage(suggestion, null) },
                            shape = CircleShape,
                            color = HyperTheme.colors.cardSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("ai_chat_chip_${suggestion.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}")
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = HyperTheme.colors.supportingText,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Floating Pill Composer (ChatGPT / Gemini style)
            val composerScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 12.dp)
                    .padding(top = 4.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = HyperTheme.colors.cardSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Attached Image Preview inside top of composer pill
                        attachedImage?.let { item ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = HyperTheme.colors.deepSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, top = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Image(
                                        painter = rememberAsyncImagePainter(model = File(item.localPath)),
                                        contentDescription = "Attached image preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.displayName,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.mimeType.substringAfter('/').uppercase(Locale.US)} · ${(item.sizeBytes / 1024).coerceAtLeast(1)} KB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = HyperTheme.colors.mutedText
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            PaymentEvidenceStorage.deleteFile(item.localPath)
                                            attachedImage = null
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Remove image",
                                            tint = HyperTheme.colors.mutedText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            // Left: (+) Attach image (strictly PNG/JPG/JPEG under 1 MB)
                            IconButton(
                                onClick = {
                                    chatImagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .testTag("support_attach_image_button")
                                    .semantics { contentDescription = "Attach PNG or JPG image under 1 MB" }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(HyperTheme.colors.elevatedSurface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Attach image",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            // Center: Dynamic multi-line scrolling chat input (48.dp exact single-line center)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 2.dp)
                                    .heightIn(min = 48.dp, max = 148.dp)
                                    .verticalScroll(composerScrollState)
                                    .padding(vertical = 13.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (inputText.isEmpty()) {
                                    Text(
                                        text = if (isBusy) "Assistant is replying..." else dsuConfig.composerPlaceholder,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 15.5.sp,
                                            lineHeight = 22.sp
                                        ),
                                        color = HyperTheme.colors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = inputText,
                                    onValueChange = { if (it.length <= 4000) onDraftChanged(it) },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.5.sp,
                                        lineHeight = 22.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                                    singleLine = false,
                                    minLines = 1,
                                    maxLines = Int.MAX_VALUE,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        imeAction = ImeAction.Default
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ai_chat_input")
                                )
                            }

                            // Right: Circular Send Button
                            val canSend = (inputText.trim().isNotEmpty() || attachedImage != null) && !isBusy
                            IconButton(
                                onClick = sendCurrent,
                                enabled = canSend,
                                modifier = Modifier
                                    .testTag("ai_chat_send_button")
                                    .semantics { contentDescription = "Send message" }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (canSend) MaterialTheme.colorScheme.primary
                                            else HyperTheme.colors.elevatedSurface
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send message",
                                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                        else HyperTheme.colors.mutedText.copy(alpha = 0.6f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = dsuConfig.footerCaption,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = HyperTheme.colors.mutedText.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 94.dp, start = 16.dp, end = 16.dp)
        )
    }

    if (showClearChatDialog) {
        AlertDialog(
            onDismissRequest = { showClearChatDialog = false },
            containerColor = HyperTheme.colors.elevatedSurface,
            shape = RoundedCornerShape(22.dp),
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Clear Recent Chat?",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = "Clearing this chat will permanently delete your recent messages and chat memory from our servers. This cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = HyperTheme.colors.supportingText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearChatDialog = false
                        attachedImage?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
                        attachedImage = null
                        onDraftChanged("")
                        onClearChat()
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar("Chat history permanently deleted")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("support_confirm_clear_chat_button")
                ) {
                    Text("Delete Permanently", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearChatDialog = false },
                    modifier = Modifier.testTag("support_cancel_clear_chat_button")
                ) {
                    Text("Cancel", color = HyperTheme.colors.supportingText)
                }
            }
        )
    }

    if (showBugReportSheet) {
        BugReportModalSheet(
            onDismiss = { showBugReportSheet = false },
            onSubmit = onSubmitBugReport,
            onSubmitted = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        )
    }
}

@Composable
private fun SupportWelcomeCanvas(
    playerName: String,
    welcomeSubtitle: String,
    starterCards: List<StarterCardSpec>,
    channels: List<String>,
    onPromptClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val glowColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (HyperTheme.colors.isDark) 0.08f else 0.05f)
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Atmospheric radial glow emblem (Gemini / ChatGPT signature centerpiece)
        Box(
            modifier = Modifier
                .size(84.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.7f
                        )
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(HyperTheme.colors.elevatedSurface)
                    .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = "Support Assistant",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Hello, $playerName",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = welcomeSubtitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                lineHeight = 22.sp
            ),
            color = HyperTheme.colors.mutedText,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )

        Spacer(modifier = Modifier.height(28.dp))

        // 2x2 Bento Prompt Grid
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            starterCards.chunked(2).forEach { rowCards ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowCards.forEach { card ->
                        StarterPromptCard(
                            spec = card,
                            onClick = { onPromptClick(card.prompt) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (channels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(22.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = HyperTheme.colors.cardSurface,
                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "OFFICIAL SUPPORT CHANNELS",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = HyperTheme.colors.mutedText
                    )
                    channels.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.supportingText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StarterPromptCard(
    spec: StarterCardSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HyperTheme.colors.elevatedSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = spec.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    ),
                    color = HyperTheme.colors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Right-aligned soft pill user prompt (ChatGPT / Gemini style).
 */
@Composable
private fun UserPromptBubble(message: AiChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 22.dp,
                topEnd = 22.dp,
                bottomStart = 22.dp,
                bottomEnd = 6.dp
            ),
            color = HyperTheme.colors.elevatedSurface,
            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                if (!message.attachmentLabel.isNullOrBlank()) {
                    Text(
                        text = "Image: ${message.attachmentLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = HyperTheme.colors.supportingText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        lineHeight = 22.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/**
 * Full-width editorial assistant reply with minimal left emblem & copy action bar
 * (ChatGPT / Gemini prose layout — no heavy surrounding box).
 */
@Composable
private fun AssistantProseTurn(
    message: AiChatMessage,
    dsuEnabled: Boolean,
    isAuthenticated: Boolean,
    inlineFeedbackEnabled: Boolean,
    actionCardsEnabled: Boolean,
    onCopy: () -> Unit,
    onActionClick: (SupportActionCard) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onJoinMatch: suspend (String) -> Result<String>,
    onUpdatePassword: suspend (String) -> Result<Unit>,
    onToast: (String) -> Unit,
    onFeedback: (Int) -> Unit
) {
    val canRate = inlineFeedbackEnabled &&
        !message.id.startsWith("local-") &&
        !message.id.startsWith("err-") &&
        !message.id.startsWith("streaming-")
    val activeEnvelope = if (dsuEnabled && !message.isStreaming) message.dsuEnvelope else null
    val envelopeHasActions = activeEnvelope != null && (
        activeEnvelope.actions.isNotEmpty() ||
            activeEnvelope.content.any { it is DsuBlock.ActionGroup }
        )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(HyperTheme.colors.elevatedSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (activeEnvelope != null) {
                DynamicEnvelopeView(
                    envelope = activeEnvelope,
                    isAuthenticated = isAuthenticated,
                    isStreaming = message.isStreaming,
                    onNavigateRoute = onNavigateRoute,
                    onJoinMatch = onJoinMatch,
                    onUpdatePassword = onUpdatePassword,
                    onToast = onToast
                )
            } else {
                SafeMarkdownText(
                    markdown = message.content,
                    isStreaming = message.isStreaming
                )
            }

            // Native clickable navigation action cards returned by backend (legacy fallback when DSU envelope has none)
            if (actionCardsEnabled && !message.isStreaming && !envelopeHasActions && message.actionCards.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    message.actionCards.forEach { card ->
                        Surface(
                            onClick = { onActionClick(card) },
                            shape = RoundedCornerShape(14.dp),
                            color = HyperTheme.colors.cardSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("support_action_card_${card.label.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = card.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = HyperTheme.colors.supportingText,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (!message.isStreaming) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier
                            .testTag("support_copy_response_button")
                            .semantics { contentDescription = "Copy response" }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy response",
                            tint = HyperTheme.colors.mutedText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (canRate) {
                        IconButton(
                            onClick = { onFeedback(1) },
                            modifier = Modifier
                                .testTag("support_feedback_up_button")
                                .semantics { contentDescription = "Helpful response" }
                        ) {
                            Icon(
                                imageVector = if (message.feedbackRating == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                contentDescription = "Helpful response",
                                tint = if (message.feedbackRating == 1) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { onFeedback(-1) },
                            modifier = Modifier
                                .testTag("support_feedback_down_button")
                                .semantics { contentDescription = "Not helpful" }
                        ) {
                            Icon(
                                imageVector = if (message.feedbackRating == -1) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                                contentDescription = "Not helpful",
                                tint = if (message.feedbackRating == -1) MaterialTheme.colorScheme.onSurface else HyperTheme.colors.mutedText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (message.createdAt.isNotBlank()) {
                        Text(
                            text = message.createdAt,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = HyperTheme.colors.mutedText,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantThinkingTurn(animate: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_chat_typing_indicator")
            .semantics { contentDescription = "Assistant is thinking" },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(HyperTheme.colors.elevatedSurface)
                .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp)
            )
        }

        if (animate) {
            val transition = rememberInfiniteTransition(label = "thinking_dots")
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ThinkingDot(d1)
                ThinkingDot(d2)
                ThinkingDot(d3)
                Text(
                    text = "Thinking",
                    style = MaterialTheme.typography.bodySmall,
                    color = HyperTheme.colors.mutedText,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        } else {
            Text(
                text = "Thinking...",
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.mutedText
            )
        }
    }
}

@Composable
private fun ThinkingDot(alpha: Float) {
    Box(
        modifier = Modifier
            .size(6.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface)
    )
}
