package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.HyperTheme

/**
 * Full-screen, strictly non-dismissible processing lock overlay shown during H-SPVRS
 * receipt image processing, OCR extraction, and evidence submission.
 *
 * Security & continuity guarantees:
 * - Intercepts hardware/gesture back press via `BackHandler(enabled = true) {}`.
 * - Consumes all pointer taps so underlying screens cannot be navigated.
 * - Exposes zero close/cancel buttons until processing lock is released by backend response.
 */
@Composable
fun PaymentProcessingOverlay(
    stageLabel: String,
    orderCode: String? = null,
    attemptCode: String? = null
) {
    BackHandler(enabled = true) { /* Intentionally blocked while processing evidence */ }

    val blockingInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f))
            .clickable(
                interactionSource = blockingInteraction,
                indication = null,
                onClick = {}
            )
            .testTag("hspvrs_processing_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = HyperTheme.colors.cardSurface,
            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onSurface,
                        trackColor = HyperTheme.colors.subtleDivider,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(64.dp)
                    )
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = "Verifying payment evidence",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Text(
                    text = "Verifying Receipt",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.3.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stageLabel,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = HyperTheme.colors.supportingText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("hspvrs_processing_stage")
                )

                if (!orderCode.isNullOrBlank() || !attemptCode.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HyperTheme.colors.deepSurface,
                        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                    ) {
                        val parts = buildList {
                            orderCode?.takeIf { it.isNotBlank() }?.let { add("Order $it") }
                            attemptCode?.takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                        Text(
                            text = parts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = HyperTheme.colors.mutedText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "Please keep the app open until your receipt is safely submitted.",
                    style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                    color = HyperTheme.colors.mutedText,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
