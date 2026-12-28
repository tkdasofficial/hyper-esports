package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Intent
import android.net.Uri
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.auth.AuthResult
import com.example.data.auth.EncryptedSessionStore
import com.example.data.auth.SupabaseAuthService
import com.example.data.supabase.config.SupabaseConfig
import com.example.reminders.ReminderNotificationPoster
import com.example.util.PerformanceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.heaven.messaging.HNCM
import org.heaven.messaging.HNCMAuthProvider
import org.heaven.messaging.HNCMConfiguration
import org.heaven.messaging.HNCMDeepLinkIntentFactory
import org.heaven.messaging.HNCMLogger

/**
 * Custom Application configuring a memory-bounded Coil ImageLoader
 * tuned to the device's RAM tier, releasing image caches on memory pressure,
 * and initializing HNCM SDK + Hyper Auto Reminders channels.
 */
class HyperApplication : Application(), ImageLoaderFactory {

    lateinit var performanceProfile: PerformanceProfile
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        performanceProfile = PerformanceProfile.detect(this)
        runCatching { ReminderNotificationPoster.ensureChannels(this) }
            .onFailure { HNCMLogger.error("reminder_channels_init_failed", throwable = it) }
        runCatching { initializeHNCM() }
            .onFailure { HNCMLogger.error("hncm_init_failed", throwable = it) }
    }

    private fun initializeHNCM() {
        val sessionStore = EncryptedSessionStore(this)
        val authService = SupabaseAuthService()
        val authProvider = object : HNCMAuthProvider {
            override suspend fun getAccessToken(): String? {
                val session = sessionStore.load() ?: return null
                return if (session.isExpired(System.currentTimeMillis() / 1000L)) {
                    refreshAccessToken()
                } else {
                    session.accessToken
                }
            }

            override suspend fun getUserId(): String? = sessionStore.load()?.userId

            override suspend fun refreshAccessToken(): String? {
                val session = sessionStore.load() ?: return null
                return when (val refreshed = authService.refreshSession(session.refreshToken)) {
                    is AuthResult.Success -> {
                        sessionStore.save(refreshed.data)
                        refreshed.data.accessToken
                    }
                    is AuthResult.Failure -> null
                }
            }
        }

        val config = HNCMConfiguration(
            supabaseUrl = SupabaseConfig.SUPABASE_URL,
            supabasePublishableKey = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY,
            applicationId = BuildConfig.APPLICATION_ID,
            appVersion = BuildConfig.VERSION_NAME,
            smallIconRes = R.drawable.ic_launcher_monochrome,
            enableRealtimeSignal = false,
            enableLegacyNotificationsFallback = true,
            deepLinkIntentFactory = HNCMDeepLinkIntentFactory { ctx, message ->
                val link = message.deepLink
                    ?.takeIf { it.startsWith("com.heaven.hyperesports://") }
                    ?: "com.heaven.hyperesports://notifications"
                Intent(ctx, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse(link)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            }
        )

        HNCM.initialize(
            context = this,
            configuration = config,
            authProvider = authProvider
        )
        // Avoid blocking cold-start main thread on Android Keystore binder IPC.
        appScope.launch {
            if (runCatching { sessionStore.load() }.getOrNull() != null) {
                HNCM.scheduleRecoveryWork()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        val profile = if (::performanceProfile.isInitialized) {
            performanceProfile
        } else {
            PerformanceProfile.detect(this)
        }
        val decodeDispatcher = Dispatchers.IO.limitedParallelism(profile.imageDecodeParallelism)
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(profile.imageMemoryCachePercent)
                    .strongReferencesEnabled(!profile.isLowEndDevice)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(profile.imageDiskCacheBytes)
                    .build()
            }
            .decoderDispatcher(decodeDispatcher)
            .transformationDispatcher(decodeDispatcher)
            .allowHardware(true)
            .allowRgb565(profile.isLowEndDevice)
            .crossfade(profile.imageCrossfadeEnabled)
            .respectCacheHeaders(false)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val isLowEnd = ::performanceProfile.isInitialized && performanceProfile.isLowEndDevice
        val shouldClear = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            (isLowEnd && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        if (shouldClear) {
            Coil.imageLoader(this).memoryCache?.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        Coil.imageLoader(this).memoryCache?.clear()
    }
}
