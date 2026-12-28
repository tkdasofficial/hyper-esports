package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LegalPage
import com.example.data.supabase.SupabaseLegalRepository
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseResult
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperTopBar
import com.example.ui.components.LegalDocumentSkeleton
import com.example.ui.theme.HyperTheme

private sealed interface LegalUiState {
    data object Loading : LegalUiState
    data class Published(val page: LegalPage) : LegalUiState
    data object PendingPublication : LegalUiState
    data class Error(val message: String) : LegalUiState
}

@Composable
fun TermsScreen(onBack: () -> Unit) {
    LegalDocumentScreen(
        pageType = "TERMS_OF_SERVICE",
        fallbackTitle = "Terms & Conditions",
        onBack = onBack
    )
}

@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    LegalDocumentScreen(
        pageType = "PRIVACY_POLICY",
        fallbackTitle = "Privacy Policy",
        onBack = onBack
    )
}

/**
 * Dynamically loads published legal content from `public.legal_pages` via
 * `get_published_legal_page` RPC. Contains no hardcoded legal policy text.
 */
@Composable
private fun LegalDocumentScreen(
    pageType: String,
    fallbackTitle: String,
    onBack: () -> Unit
) {
    val repository = remember {
        SupabaseLegalRepository(SupabaseRestClient(tokenProvider = { null }))
    }
    var uiState by remember { mutableStateOf<LegalUiState>(LegalUiState.Loading) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(pageType, retryTick) {
        uiState = LegalUiState.Loading
        uiState = when (val res = repository.fetchPublishedPage(pageType)) {
            is SupabaseResult.Success -> {
                val page = res.data
                if (page == null) LegalUiState.PendingPublication else LegalUiState.Published(page)
            }
            is SupabaseResult.Failure -> LegalUiState.Error(res.message)
        }
    }

    val headerTitle = (uiState as? LegalUiState.Published)?.page?.title ?: fallbackTitle

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(title = headerTitle, showBack = true, onBackClick = onBack)

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AnimatedContent(
                    targetState = uiState,
                    transitionSpec = {
                        fadeIn(tween(HyperMotion.CONTENT_SWAP_MS, easing = HyperMotion.EaseOutExpo)) togetherWith
                            fadeOut(tween(140))
                    },
                    contentKey = { it::class },
                    label = "legal_state_transition"
                ) { state ->
                when (state) {
                    LegalUiState.Loading -> {
                        LegalDocumentSkeleton(
                            modifier = Modifier.testTag("legal_loading_indicator")
                        )
                    }

                    LegalUiState.PendingPublication -> {
                        Surface(
                            shape = RoundedCornerShape(19.dp),
                            color = HyperTheme.colors.elevatedSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("legal_pending_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = "Pending publication",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "This document has not been published yet. Please check back once the official version is released.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.supportingText
                                )
                            }
                        }
                    }

                    is LegalUiState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(19.dp),
                            color = HyperTheme.colors.elevatedSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Button(
                                    onClick = { retryTick++ },
                                    modifier = Modifier.testTag("legal_retry_button")
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                    }

                    is LegalUiState.Published -> {
                        val page = state.page
                        val sections = remember(page.content) { parseLegalSections(page.content) }

                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(
                            shape = RoundedCornerShape(19.dp),
                            color = HyperTheme.colors.elevatedSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "VERSION ${page.version}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                page.publishedAt?.let { date ->
                                    Text(
                                        text = "Published $date",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                }
                            }
                        }

                        HyperGroupedCard(headerTitle = page.title) {
                            sections.forEachIndexed { index, (heading, body) ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "SECTION ${(index + 1).toString().padStart(2, '0')}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 1.2.sp,
                                            fontSize = 10.sp
                                        ),
                                        color = HyperTheme.colors.mutedText
                                    )
                                    if (heading.isNotBlank()) {
                                        Text(
                                            text = heading,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.supportingText
                                    )
                                }
                                if (index < sections.lastIndex) {
                                    HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.elevatedSurface)
                                }
                            }
                        }
                        }
                    }
                }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

private fun parseLegalSections(rawContent: String): List<Pair<String, String>> {
    val chunks = rawContent.split(Regex("\\n\\s*\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
    if (chunks.isEmpty()) return listOf("" to rawContent.trim())
    return chunks.map { block ->
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size >= 2 && lines.first().startsWith("#")) {
            lines.first().trimStart('#').trim() to lines.drop(1).joinToString("\n")
        } else {
            "" to block
        }
    }
}
