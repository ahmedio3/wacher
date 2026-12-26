package com.aria.stream.utils

import android.content.Context
import java.io.File
import kotlin.math.abs

/**
 * Playback and download settings (1.4.3): one place that reads and writes
 * them, so Settings, the player and the download queue can never disagree
 * about what a value means or what it defaults to.
 *
 * Defaults preserve the behaviour from before these settings existed:
 * speed 1x, automatic quality 480p, downloads on any network, and neither
 * auto-play-next nor auto-skip until the user turns them on.
 */
object PlaybackSettings {

    /** Speeds the settings row offers, in display order. */
    val speedOptions: List<Float> = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

    /** Qualities the per-source rows offer, in display order. */
    val qualityOptions: List<Int> = listOf(360, 480, 720, 1080)

    /**
     * Stream sources that carry a default quality, in display order.
     * Every extension shares the one fixed "extensions" key: the
     * viewer picks a quality for extension streams as a class, not
     * one row per installed extension.
     */
    val qualitySources: List<String> = listOf("moviebox", "extensions")

    /** Full source name for a settings row; the short label stays in pills. */
    fun sourceName(source: String): String = when (source) {
        "moviebox" -> "MovieBox (MB)"
        "extensions" -> "الإضافات"
        else -> source
    }

    /**
     * The settings key a stream origin reads its default quality
     * from. Extension origins carry the extension's label
     * ("ext:Anime3rb"); they all map to the fixed "extensions" key
     * instead of each label silently falling back to 480p.
     */
    fun qualitySourceKey(streamOrigin: String): String =
        if (streamOrigin.startsWith("ext:")) "extensions" else streamOrigin

    private fun prefs(context: Context) = AriaPrefs.get(context)

    // --- Default playback speed ---

    fun defaultSpeed(context: Context): Float =
        sanitizeSpeed(prefs(context).getFloat(PrefsKeys.DEFAULT_PLAYBACK_SPEED, 1f))

    fun setDefaultSpeed(context: Context, speed: Float) {
        prefs(context).edit()
            .putFloat(PrefsKeys.DEFAULT_PLAYBACK_SPEED, sanitizeSpeed(speed))
            .apply()
    }

    /** A stored speed that is not one of the offered steps reads as 1x. */
    fun sanitizeSpeed(speed: Float): Float =
        if (speed in speedOptions) speed else 1f

    /** 1f -> "1x", 1.25f -> "1.25x" (no trailing zeros). */
    fun speedLabel(speed: Float): String =
        speed.toString().removeSuffix(".0") + "x"

    // --- Default quality per source ---

    /**
     * The quality the user picked for [source], or null when they never
     * picked one. Null matters: playback falls back to 480p (the old
     * automatic pick) while the MovieBox download sheet keeps its own
     * 1080p starting point, so adding the setting changes nothing until
     * it is actually used.
     */
    fun chosenQuality(context: Context, source: String): Int? {
        val stored = prefs(context).getInt(PrefsKeys.defaultQuality(source), 0)
        return stored.takeIf { it in qualityOptions }
    }

    /** The quality playback starts at for [source]. */
    fun playbackQuality(context: Context, source: String): Int =
        chosenQuality(context, source) ?: 480

    fun setQuality(context: Context, source: String, quality: Int) {
        if (quality !in qualityOptions) return
        prefs(context).edit()
            .putInt(PrefsKeys.defaultQuality(source), quality)
            .apply()
    }

    /** Back to automatic: no explicit quality is stored any more. */
    fun clearQuality(context: Context, source: String) {
        prefs(context).edit()
            .remove(PrefsKeys.defaultQuality(source))
            .apply()
    }

    /**
     * Which of [resolutions] playback starts with when [preferred] is the
     * default: the exact quality when offered, otherwise the nearest one.
     * A 4K entry is never the automatic pick on a phone (it is a
     * multi-gigabyte file) unless it is the only stream there is, and a
     * stream with no usable label (0) goes last, as before.
     */
    fun chooseResolution(resolutions: List<Int>, preferred: Int): Int? {
        if (resolutions.isEmpty()) return null
        if (preferred in resolutions) return preferred
        val usable = resolutions.filter { it in 1..1440 }
        if (usable.isEmpty()) return resolutions.first()
        // Nearest to the preference; on a tie the lower one wins, so a
        // 720p preference between 480p and 960p starts light.
        return usable.minWithOrNull(
            compareBy<Int>({ abs(it - preferred) }, { it })
        )
    }

    // --- Toggles ---

    fun wifiOnlyDownloads(context: Context): Boolean =
        prefs(context).getBoolean(PrefsKeys.WIFI_ONLY_DOWNLOADS, false)

    fun setWifiOnlyDownloads(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PrefsKeys.WIFI_ONLY_DOWNLOADS, enabled).apply()
    }

    fun autoPlayNextEpisode(context: Context): Boolean =
        prefs(context).getBoolean(PrefsKeys.AUTO_PLAY_NEXT_EPISODE, false)

    fun setAutoPlayNextEpisode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PrefsKeys.AUTO_PLAY_NEXT_EPISODE, enabled).apply()
    }

    fun autoSkipIntro(context: Context): Boolean =
        prefs(context).getBoolean(PrefsKeys.AUTO_SKIP_INTRO, false)

    fun setAutoSkipIntro(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PrefsKeys.AUTO_SKIP_INTRO, enabled).apply()
    }

    // --- Storage sizes ---

    /** Total bytes under [dir], 0 when it does not exist. Call off the UI thread. */
    fun directorySize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Bytes of downloaded videos and subtitles (files/downloads). */
    fun downloadsSize(context: Context): Long =
        directorySize(File(context.filesDir, "downloads"))

    /** Bytes of the app cache (image cache included), internal and external. */
    fun cacheSize(context: Context): Long =
        directorySize(context.cacheDir) + directorySize(context.externalCacheDir)

    /**
     * Empties the cache directories. Downloads, saved images and every
     * setting live outside them and are untouched. Call off the UI thread.
     */
    fun clearCache(context: Context) {
        listOfNotNull(context.cacheDir, context.externalCacheDir).forEach { dir ->
            dir.listFiles()?.forEach { child -> child.deleteRecursively() }
        }
    }
}
