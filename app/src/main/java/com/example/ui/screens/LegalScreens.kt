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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.LegalPage
import com.example.ui.components.HyperCircleIconButton
import com.example.ui.components.HyperMotion
import com.example.ui.components.LegalDocumentSkeleton
import com.example.ui.components.SafeMarkdownText
import com.example.ui.theme.HyperTheme
import kotlinx.coroutines.flow.StateFlow

sealed interface LegalUiState {
    data object Loading : LegalUiState
    data class Published(
        val page: LegalPage,
        val isOfflineFallback: Boolean = false,
        val syncError: String? = null
    ) : LegalUiState
    data object Empty : LegalUiState
    data class Error(val message: String) : LegalUiState
}

@Composable
fun TermsScreen(
    legalStateFlow: StateFlow<Map<String, LegalUiState>>? = null,
    onRefresh: () -> Unit = {},
    onBack: () -> Unit,
    onOpenSupport: () -> Unit = {},
    staticStateOverride: LegalUiState? = null
) {
    LegalDocumentScreen(
        pageType = "TERMS_OF_SERVICE",
        staticTitle = "Terms of Service",
        legalStateFlow = legalStateFlow,
        onRefresh = onRefresh,
        onBack = onBack,
        onOpenSupport = onOpenSupport,
        staticStateOverride = staticStateOverride
    )
}

@Composable
fun PrivacyPolicyScreen(
    legalStateFlow: StateFlow<Map<String, LegalUiState>>? = null,
    onRefresh: () -> Unit = {},
    onBack: () -> Unit,
    onOpenSupport: () -> Unit = {},
    staticStateOverride: LegalUiState? = null
) {
    LegalDocumentScreen(
        pageType = "PRIVACY_POLICY",
        staticTitle = "Privacy Policy",
        legalStateFlow = legalStateFlow,
        onRefresh = onRefresh,
        onBack = onBack,
        onOpenSupport = onOpenSupport,
        staticStateOverride = staticStateOverride
    )
}

/**
 * Static header strictly outside DUS control:
 * - Left: Back button
 * - Center: Static page title ("Terms of Service" or "Privacy Policy")
 * - Right: Support button
 */
@Composable
private fun StaticLegalHeader(
    title: String,
    onBack: () -> Unit,
    onOpenSupport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .testTag("legal_static_header")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 6.dp)
        ) {
            HyperCircleIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                onClick = onBack,
                containerColor = HyperTheme.colors.cardSurface,
                iconTint = MaterialTheme.colorScheme.onSurface,
                testTag = "topbar_back_button",
                modifier = Modifier.align(Alignment.CenterStart)
            )

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    letterSpacing = (-0.2).sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 56.dp)
                    .testTag("legal_header_title")
            )

            HyperCircleIconButton(
                icon = Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = "Support",
                onClick = onOpenSupport,
                containerColor = HyperTheme.colors.cardSurface,
                iconTint = MaterialTheme.colorScheme.onSurface,
                testTag = "topbar_support_button",
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
    }
}

/**
 * Dynamically renders published Terms of Service / Privacy Policy content via the
 * existing DUS + Supabase `legal_pages` pipeline. The header above is completely
 * static and outside DUS control. Contains no hardcoded policy text.
 */
@Composable
private fun LegalDocumentScreen(
    pageType: String,
    staticTitle: String,
    legalStateFlow: StateFlow<Map<String, LegalUiState>>?,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onOpenSupport: () -> Unit,
    staticStateOverride: LegalUiState? = null
) {
    val flowStateMap = legalStateFlow?.collectAsStateWithLifecycle()?.value
    val uiState: LegalUiState = staticStateOverride
        ?: flowStateMap?.get(pageType)
        ?: LegalUiState.Loading

    LaunchedEffect(pageType, staticStateOverride == null) {
        if (staticStateOverride == null) {
            onRefresh()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        // Static header — never modified by DUS content or backend metadata
        StaticLegalHeader(
            title = staticTitle,
            onBack = onBack,
            onOpenSupport = onOpenSupport
        )

        // Only the content area below the header is dynamically driven by DUS
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("legal_dynamic_content_area"),
            contentAlignment = Alignment.TopCenter
        ) {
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

                        LegalUiState.Empty -> {
                            Surface(
                                shape = RoundedCornerShape(19.dp),
                                color = HyperTheme.colors.elevatedSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("legal_empty_state")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Info,
                                        contentDescription = "No content available",
                                        tint = HyperTheme.colors.mutedText,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Text(
                                        text = "No content available",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                    TextButton(
                                        onClick = onRefresh,
                                        modifier = Modifier.testTag("legal_refresh_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Refresh")
                                    }
                                }
                            }
                        }

                        is LegalUiState.Error -> {
                            Surface(
                                shape = RoundedCornerShape(19.dp),
                                color = HyperTheme.colors.elevatedSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("legal_error_state")
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = state.message.ifBlank { "Unable to load content right now." },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Button(
                                        onClick = onRefresh,
                                        modifier = Modifier.testTag("legal_retry_button")
                                    ) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }

                        is LegalUiState.Published -> {
                            val page = state.page
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.testTag("legal_published_content")
                            ) {
                                if (state.isOfflineFallback) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = HyperTheme.colors.cardSurface,
                                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("legal_offline_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CloudOff,
                                                contentDescription = "Offline saved copy",
                                                tint = HyperTheme.colors.mutedText,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Showing saved copy. Couldn't refresh right now.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = HyperTheme.colors.supportingText,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = onRefresh,
                                                modifier = Modifier.testTag("legal_offline_retry_button")
                                            ) {
                                                Text("Retry")
                                            }
                                        }
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = HyperTheme.colors.elevatedSurface,
                                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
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

                                Surface(
                                    shape = RoundedCornerShape(19.dp),
                                    color = HyperTheme.colors.cardSurface,
                                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Box(modifier = Modifier.padding(16.dp)) {
                                        SafeMarkdownText(markdown = page.content)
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
