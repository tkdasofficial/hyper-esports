package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.navigation.HyperApp
import com.example.ui.theme.HyperEsportsTheme
import com.example.ui.theme.shouldUseDarkTheme
import com.example.ui.viewmodel.HyperViewModel
import com.example.util.LocalPerformanceProfile
import com.example.util.PerformanceProfile

class MainActivity : ComponentActivity() {

    private val viewModel: HyperViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        handleAuthDeepLink(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val darkTheme = shouldUseDarkTheme(uiState.appearanceMode)

            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            val performanceProfile = remember {
                (application as? HyperApplication)?.performanceProfile
                    ?: PerformanceProfile.detect(applicationContext)
            }

            CompositionLocalProvider(LocalPerformanceProfile provides performanceProfile) {
                HyperEsportsTheme(darkTheme = darkTheme) {
                    HyperApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthDeepLink(intent)
    }

    private fun handleAuthDeepLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "com.heaven.hyperesports" && uri.host == "auth") {
            // Native Email OTP and Google Credential Manager handle sign-in directly.
            // Ignore any unexpected token payloads in external URIs to prevent token injection.
            intent.data = null
        }
    }
}
