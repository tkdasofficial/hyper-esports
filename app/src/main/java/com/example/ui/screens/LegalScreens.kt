package com.example.ui.screens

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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.HyperGroupedCard
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.HyperTheme

private val termsPlaceholderSections = listOf(
    "Document Pending Publication" to
        "Hyper eSports Terms & Conditions are currently pending final legal review and will be published before commercial launch.",
    "Fair Play & Account Integrity" to
        "Players must use accurate Free Fire IGN and UID information. Emulators, scripts, exploits, and account sharing are strictly prohibited."
)

private val privacyPlaceholderSections = listOf(
    "Document Pending Publication" to
        "The Hyper eSports Privacy Policy is currently pending final legal review and will be published before commercial launch.",
    "Account & Data Security" to
        "Authentication tokens are stored securely on your device using Android Keystore encryption, and database access is protected by row-level security."
)

@Composable
fun TermsScreen(onBack: () -> Unit) {
    LegalDocumentScreen(
        title = "Terms & Conditions",
        sections = termsPlaceholderSections,
        onBack = onBack
    )
}

@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    LegalDocumentScreen(
        title = "Privacy Policy",
        sections = privacyPlaceholderSections,
        onBack = onBack
    )
}

/**
 * Legal document screen matching the web blueprint reference:
 * bordered Charcoal `PENDING LEGAL REVIEW` alert banner + grouped `SECTION 01`, `SECTION 02` rows.
 */
@Composable
private fun LegalDocumentScreen(
    title: String,
    sections: List<Pair<String, String>>,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(title = title, showBack = true, onBackClick = onBack)

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HyperTheme.colors.elevatedSurface,
                    border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "PENDING LEGAL REVIEW — Official policy text will be published prior to live launch.",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp
                            ),
                            color = HyperTheme.colors.supportingText
                        )
                    }
                }

                HyperGroupedCard(headerTitle = title) {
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
                            Text(
                                text = heading,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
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

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
