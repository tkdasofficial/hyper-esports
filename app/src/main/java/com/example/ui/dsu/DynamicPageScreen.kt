package com.example.ui.dsu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.dsu.DsuBlock
import com.example.data.dsu.DsuEnvelope
import com.example.data.dsu.DsuElementRegistry
import com.example.data.dsu.LocalDsuRuntime
import com.example.ui.components.HyperTopBar

/**
 * Generic shipped Compose host for AMC-composed remote pages (`dsu_page/{pageId}`).
 * Only renders allowlisted [DsuBlock] components via [DynamicEnvelopeView]; never
 * executes arbitrary remote code or navigates to non-allowlisted routes.
 */
@Composable
fun DynamicPageScreen(
    pageId: String,
    isAuthenticated: Boolean,
    onBack: () -> Unit,
    onNavigateRoute: (String) -> Unit,
    onJoinMatch: suspend (String) -> Result<String> = { Result.failure(IllegalStateException("Action unavailable on this page.")) },
    onUpdatePassword: suspend (String) -> Result<Unit> = { Result.failure(IllegalStateException("Action unavailable on this page.")) },
    onToast: (String) -> Unit = {}
) {
    BackHandler(onBack = onBack)

    val dsu = LocalDsuRuntime.current
    val page = dsu.remotePage(pageId)
    val pageTitle = page?.title ?: "Page Unavailable"

    Scaffold(
        topBar = {
            HyperTopBar(
                title = pageTitle,
                showBack = true,
                onBackClick = onBack
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("dynamic_page_screen_$pageId")
    ) { innerPadding ->
        if (page == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "This page is not currently available.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "It may have been unpublished or requires a newer app version.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val envelope = DsuEnvelope(
                schemaVersion = page.schemaVersion,
                responseId = "page_${page.pageId}_v${page.version}",
                type = "remote_page",
                configurationVersion = page.version,
                content = page.blocks.ifEmpty {
                    listOf(DsuBlock.Caption("No content blocks configured for this page yet."))
                }
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                DynamicEnvelopeView(
                    envelope = envelope,
                    isAuthenticated = isAuthenticated,
                    onNavigateRoute = { route ->
                        val target = route.trim()
                        if (DsuElementRegistry.isAllowedRoute(target)) {
                            onNavigateRoute(target)
                        }
                    },
                    onJoinMatch = onJoinMatch,
                    onUpdatePassword = onUpdatePassword,
                    onToast = onToast
                )
            }
        }
    }
}
