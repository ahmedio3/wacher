package com.aria.stream

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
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
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            // A second call after the client started is not fatal.
        }
        // Report uncaught exceptions to the app's own endpoint, then let the
        // previous handler (Crashlytics) finish the crash as usual.
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            ""
        }
        val versionCode = try {
            packageManager.getPackageInfo(packageName, 0).let {
                @Suppress("DEPRECATION")
                it.versionCode
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            0
        }
        com.aria.stream.utils.CrashReporter.install(this, versionName, versionCode)
        // The one playback-position store; its cache fills off the main
        // thread so the player and the download rows can read synchronously.
        com.aria.stream.data.local.PlaybackPositionStore.init(this)
        // One listener for the whole app, so a screen can say "no network" the
        // moment it is true instead of waiting for a socket to die.
        com.aria.stream.utils.NetworkMonitor.start(this)
        // The first getSharedPreferences for a file parses its whole XML on the
        // calling thread, and a few screens ask for one inside composition. Warm
        // the files this app reads once, off the main thread, so those calls find
        // a loaded file instead of doing disk work while a list is drawn.
        Thread {
            runCatching {
                for (name in PREFS_READ_BY_SCREENS) getSharedPreferences(name, MODE_PRIVATE)
            }
        }.start()
    }

    companion object {
        /** Preference files the screens open; warmed once at startup on IO. */
        private val PREFS_READ_BY_SCREENS = listOf(
            com.aria.stream.utils.AriaPrefs.NAME,
            com.aria.stream.utils.PrefsKeys.FILE_SERIES_SEASON,
            com.aria.stream.utils.PrefsKeys.FILE_LOCAL_VIDEOS,
            com.aria.stream.utils.PrefsKeys.FILE_PLAYER,
            com.aria.stream.utils.PrefsKeys.FILE_QUALITY
        )
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            // Images share the app's one OkHttp client instead of Coil
            // building a second pool and dispatcher for every poster.
            .okHttpClient { com.aria.stream.data.remote.HttpClients.base }
            .crossfade(200)
            // Every poster, still and avatar in the app goes through this loader.
            // Without a fallback a request that fails on a slow link leaves a
            // blank square that never fills, because Coil 2.7 does not retry.
            .error(R.drawable.ic_poster_fallback)
            .components { add(com.aria.stream.utils.PosterImageInterceptor()) }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            // One persistent image store for the whole app. A poster kept for
            // continue watching / history / downloads is the same file in
            // every section and stays readable with no network.
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("shared_image_cache"))
                    .maxSizeBytes(256L * 1024L * 1024L)
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .build()
    }
}
