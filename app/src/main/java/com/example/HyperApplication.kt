package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.util.PerformanceProfile

/**
 * Custom Application configuring a memory-bounded Coil ImageLoader
 * tuned to the device's RAM tier and releasing image caches on memory pressure.
 */
class HyperApplication : Application(), ImageLoaderFactory {

    lateinit var performanceProfile: PerformanceProfile
        private set

    override fun onCreate() {
        super.onCreate()
        performanceProfile = PerformanceProfile.detect(this)
    }

    override fun newImageLoader(): ImageLoader {
        val profile = if (::performanceProfile.isInitialized) {
            performanceProfile
        } else {
            PerformanceProfile.detect(this)
        }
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
            .allowRgb565(profile.isLowEndDevice)
            .crossfade(profile.imageCrossfadeEnabled)
            .respectCacheHeaders(false)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) {
            Coil.imageLoader(this).memoryCache?.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        Coil.imageLoader(this).memoryCache?.clear()
    }
}
