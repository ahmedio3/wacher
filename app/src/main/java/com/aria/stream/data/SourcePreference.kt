package com.aria.stream.data

import android.content.Context

/**
 * Which stream source the player should use. One value for the whole app: the
 * choice made in the player's source pill or in Settings is stored here and is
 * still there after a restart.
 *
 * The owner's policy (2026-12-17): "auto" means Anime4up first and MovieBox
 * second, so the Arabic source with its Arabic subtitle track is the default
 * path and MovieBox is the fallback.
 */
object SourcePreference {

    const val AUTO = "auto"
    const val STREMIO = "stremio"
    const val AKO = "ako"
    const val ANIME4UP = "anime4up"
    const val MOVIEBOX = "moviebox"

    private const val FILE = "player_prefs"
    private const val KEY = "stream_source"

    /** The three values in display order: Auto, 4Up, MB. */
    val options: List<String> = listOf(AUTO, STREMIO, AKO, ANIME4UP, MOVIEBOX)

    fun get(context: Context): String {
        val stored = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY, AUTO)
        return if (stored == STREMIO || stored == AKO || stored == ANIME4UP ||
            stored == MOVIEBOX
        ) stored else AUTO
    }

    fun set(context: Context, value: String) {
        val safe = if (value == STREMIO || value == AKO || value == ANIME4UP ||
            value == MOVIEBOX
        ) value else AUTO
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, safe)
            .apply()
    }

    /** The short label the owner asked for: Auto / 4Up / MB. */
    fun label(value: String): String = when (value) {
        STREMIO -> "ST"
        AKO -> "AKO"
        ANIME4UP -> "4Up"
        MOVIEBOX -> "MB"
        else -> "Auto"
    }
}
