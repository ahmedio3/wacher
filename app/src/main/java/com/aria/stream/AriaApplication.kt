package com.aria.stream

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import coil.request.CachePolicy

class AriaApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // Firestore keeps the last likes and names on disk, so the heart and
        // "أعجبني" open instantly and work offline.
        try {
            com.google.firebase.firestore.FirebaseFirestore.getInstance().firestoreSettings =
                com.google.firebase.firestore.FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(
                        com.google.firebase.firestore.PersistentCacheSettings.newBuilder().build()
                    )
                    .build()
        } catch (_: Exception) {
            // A second call after the client started is not fatal.
        }
        // Report uncaught exceptions to the app's own endpoint, then let the
        // previous handler (Crashlytics) finish the crash as usual.
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
        val versionCode = try {
            packageManager.getPackageInfo(packageName, 0).let {
                @Suppress("DEPRECATION")
                it.versionCode
            }
        } catch (_: Exception) {
            0
        }
        com.aria.stream.utils.CrashReporter.install(this, versionName, versionCode)
        com.aria.stream.utils.CrashFirestore.install(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .crossfade(200)
            .components { add(com.aria.stream.utils.PosterImageInterceptor()) }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .build()
    }
}
