package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.DsuFilterCatalog
import com.example.data.dsu.LocalDsuRuntime
import com.example.data.model.SupportTicket
import com.example.data.model.SupportTicketStatus
import com.example.data.validation.Validators
import com.example.ui.components.HyperCapsuleChip
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MicroTagBadge
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.launch

/**
 * Help & Support screen matching the web blueprint reference:
 * grouped FAQ accordion, `NEW REQUEST` ticket form, and `YOUR TICKETS` grouped ledger.
 */
@Composable
fun SupportScreen(
    state: HyperUiState,
    onBack: () -> Unit,
    onOpenAiChat: () -> Unit = {},
    onSubmitTicket: suspend (subject: String, category: String, message: String) -> Result<SupportTicket>
) {
    val scope = rememberCoroutineScope()
    val dsu = LocalDsuRuntime.current
    val categoryGroup = dsu.filterGroup(DsuFilterCatalog.GROUP_SUPPORT_CATEGORIES)
    val categories = remember(categoryGroup, dsu.context.appVersionCode, dsu.context.localeCode) {
        categoryGroup.visibleOptions(dsu.context.appVersionCode)
            .filter { it.isEnabled }
            .map { it.rule.supportCategory?.takeIf { s -> s.isNotBlank() } ?: it.displayLabel(dsu.context.localeCode) }
            .ifEmpty { listOf("Tournament", "Payment & Wallet", "Account") }
    }
    var selectedCategory by remember(categories) { mutableStateOf(categories.first()) }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var subjectErr by remember { mutableStateOf<String?>(null) }
    var messageErr by remember { mutableStateOf<String?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var expandedFaqId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(title = "Help & Support", showBack = true, onBackClick = onBack)

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Instant Help / AI Support Chat entry card
                item(key = "ai_support_chat_entry") {
                    Surface(
                        shape = RoundedCornerShape(19.dp),
                        color = HyperTheme.colors.cardSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(19.dp))
                            .clickable(role = Role.Button, onClick = onOpenAiChat)
                            .testTag("open_ai_support_chat_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Forum,
                                    contentDescription = "Support Assistant Chat",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Support Assistant Chat",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Black),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    MicroTagBadge(text = "KEYWORD")
                                }
                                Text(
                                    text = "Ask custom questions — keyword detection finds the best answer.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.mutedText
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open chat",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // FAQ Accordion
                item {
                    HyperGroupedCard(
                        headerTitle = "Frequently Asked Questions",
                        headerIcon = Icons.Filled.HelpOutline
                    ) {
                        if (state.faqs.isEmpty()) {
                            Text(
                                text = "FAQs are currently unavailable. Submit a ticket below or try Support Assistant Chat.",
                                style = MaterialTheme.typography.bodySmall,
                                color = HyperTheme.colors.mutedText,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        state.faqs.forEachIndexed { idx, faq ->
                            val expanded = expandedFaqId == faq.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedFaqId = if (expanded) null else faq.id }
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = faq.category.uppercase(),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.sp,
                                                fontSize = 9.5.sp
                                            ),
                                            color = HyperTheme.colors.mutedText
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = faq.question,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    val chevronRotation by animateFloatAsState(
                                        targetValue = if (expanded) 180f else 0f,
                                        animationSpec = tween(200, easing = com.example.ui.components.HyperMotion.EaseOutExpo),
                                        label = "faq_chevron_$idx"
                                    )
                                    Icon(
                                        imageVector = Icons.Filled.ExpandMore,
                                        contentDescription = if (expanded) "Collapse" else "Expand",
                                        tint = HyperTheme.colors.mutedText,
                                        modifier = Modifier.graphicsLayer { rotationZ = chevronRotation }
                                    )
                                }
                                AnimatedVisibility(
                                    visible = expanded,
                                    enter = expandVertically(tween(220, easing = com.example.ui.components.HyperMotion.EaseOutExpo)) + fadeIn(tween(180)),
                                    exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
                                ) {
                                    Text(
                                        text = faq.answer,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.supportingText,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                            }
                            if (idx < state.faqs.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                            }
                        }
                    }
                }

                // New Request Ticket Form
                item {
                    HyperGroupedCard(
                        headerTitle = "New Request",
                        headerIcon = Icons.Filled.SupportAgent
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                categories.forEach { cat ->
                                    HyperCapsuleChip(
                                        label = cat,
                                        selected = selectedCategory == cat,
                                        onClick = { selectedCategory = cat }
                                    )
                                }
                            }
                            HyperTextField(
                                value = subject,
                                onValueChange = { subject = it; subjectErr = null; feedbackMessage = null },
                                label = "Subject",
                                placeholder = "Brief summary of your issue",
                                error = subjectErr,
                                testTag = "support_subject_input"
                            )
                            HyperTextField(
                                value = message,
                                onValueChange = { message = it; messageErr = null; feedbackMessage = null },
                                label = "Message",
                                placeholder = "Describe how we can help...",
                                error = messageErr,
                                singleLine = false,
                                minLines = 3,
                                testTag = "support_message_input"
                            )
                            feedbackMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.supportingText
                                )
                            }
                            HyperPrimaryButton(
                                text = if (isSubmitting) "Sending..." else "Submit Ticket",
                                enabled = !isSubmitting,
                                onClick = {
                                    val (sErr, mErr) = Validators.validateSupportForm(subject, message)
                                    subjectErr = sErr
                                    messageErr = mErr
                                    if (sErr == null && mErr == null) {
                                        isSubmitting = true
                                        val s = subject
                                        val m = message
                                        scope.launch {
                                            val res = onSubmitTicket(s, selectedCategory, m)
                                            res.fold(
                                                onSuccess = { ticket ->
                                                    subject = ""
                                                    message = ""
                                                    feedbackMessage = "Ticket ${ticket.id} submitted (Open)."
                                                },
                                                onFailure = { err ->
                                                    feedbackMessage = err.message ?: "Unable to submit ticket."
                                                }
                                            )
                                            isSubmitting = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "support_submit_button"
                            )
                        }
                    }
                }

                // Your Tickets
                item {
                    HyperGroupedCard(
                        headerTitle = "Your Tickets",
                        headerIcon = Icons.Filled.ConfirmationNumber,
                        headerTrailing = {
                            Text(
                                text = "${state.tickets.size} total",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = HyperTheme.colors.mutedText
                            )
                        }
                    ) {
                        if (state.tickets.isEmpty()) {
                            Text(
                                text = "No support tickets submitted yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = HyperTheme.colors.mutedText,
                                modifier = Modifier.padding(16.dp)
                            )
                        } else {
                            state.tickets.forEachIndexed { idx, ticket ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${ticket.id} • ${ticket.category}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = HyperTheme.colors.mutedText
                                        )
                                        MicroTagBadge(
                                            text = ticket.status.label,
                                            inverted = ticket.status == SupportTicketStatus.OPEN
                                        )
                                    }
                                    Text(
                                        text = ticket.subject,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = ticket.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                    Text(
                                        text = ticket.createdAt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                }
                                if (idx < state.tickets.lastIndex) {
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}
