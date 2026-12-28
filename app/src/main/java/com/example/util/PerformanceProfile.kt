package com.example.util

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Runtime hardware capability profile used to reduce memory, overdraw,
 * and animation overhead on low-RAM / entry-level Android devices.
 */
@Immutable
data class PerformanceProfile(
    val isLowRamDevice: Boolean = false,
    val isLowEndDevice: Boolean = false,
    val totalRamMb: Int = 4096,
    val cpuCores: Int = 8,
    val enableGlowsAndShadows: Boolean = true,
    val enableComplexAnimations: Boolean = true,
    val imageCrossfadeEnabled: Boolean = true,
    val imageMemoryCachePercent: Double = 0.22,
    val imageDiskCacheBytes: Long = 50L * 1024L * 1024L,
    val foregroundPollIntervalMs: Long = 25_000L,
    val typingThinkDelayMinMs: Long = 650L,
    val typingThinkDelayMaxMs: Long = 1_150L,
    val typingChunkSize: Int = 3,
    val typingStepDelayMs: Long = 20L,
    val splashMinDurationMs: Long = 1_000L,
    val imageDecodeSizePx: Int = 256,
    val imagePrefetchLimit: Int = 12,
    val imageDecodeParallelism: Int = 4,
    val navTransitionDurationMs: Int = 240,
    val foregroundPollConnectedMultiplier: Int = 2
) {
    companion object {
        private const val LOW_END_RAM_THRESHOLD_MB = 3072L
        private const val LOW_END_CORE_THRESHOLD = 4

        fun detect(context: Context): PerformanceProfile {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val isLowRam = am?.isLowRamDevice == true
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(0)
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val isLowEnd = isLowRam ||
                (totalRamMb in 1 until LOW_END_RAM_THRESHOLD_MB.toInt()) ||
                (cores <= LOW_END_CORE_THRESHOLD && totalRamMb < 4096)

            return if (isLowEnd) {
                PerformanceProfile(
                    isLowRamDevice = isLowRam,
                    isLowEndDevice = true,
                    totalRamMb = totalRamMb,
                    cpuCores = cores,
                    enableGlowsAndShadows = false,
                    enableComplexAnimations = false,
                    imageCrossfadeEnabled = false,
                    imageMemoryCachePercent = 0.12,
                    imageDiskCacheBytes = 25L * 1024L * 1024L,
                    foregroundPollIntervalMs = 45_000L,
                    typingThinkDelayMinMs = 350L,
                    typingThinkDelayMaxMs = 600L,
                    typingChunkSize = 8,
                    typingStepDelayMs = 28L,
                    splashMinDurationMs = 400L,
                    imageDecodeSizePx = 192,
                    imagePrefetchLimit = 4,
                    imageDecodeParallelism = 2,
                    navTransitionDurationMs = 110,
                    foregroundPollConnectedMultiplier = 3
                )
            } else {
                PerformanceProfile(
                    isLowRamDevice = false,
                    isLowEndDevice = false,
                    totalRamMb = totalRamMb,
                    cpuCores = cores
                )
            }
        }
    }
}

val LocalPerformanceProfile = staticCompositionLocalOf { PerformanceProfile() }
