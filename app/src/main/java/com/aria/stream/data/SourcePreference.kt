package com.aria.stream.data

import android.content.Context

/**
 * Which stream source the player should use. One value for the whole app: the
 * choice made in the player's source pill or in Settings is stored here and is
 * still there after a restart.
 *
 * "auto" means Stremio first and MovieBox second: the Stremio addon is the
 * Arabic source, and MovieBox is the fallback.
 */
object SourcePreference {

    const val AUTO = "auto"
    const val STREMIO = "stremio"
    const val AKO = "ako"
    const val NUVIO = "nuvio"
    const val MOVIEBOX = "moviebox"

    private const val FILE = "player_prefs"
    private const val KEY = "stream_source"

    /** The three values in display order: Auto, 4Up, MB. */
    val options: List<String> = listOf(AUTO, STREMIO, MOVIEBOX)

    fun get(context: Context): String {
        val stored = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY, AUTO)
        return if (stored == STREMIO || stored == NUVIO || stored == AKO ||
            stored == MOVIEBOX
        ) stored else AUTO
    }

    fun set(context: Context, value: String) {
        val safe = if (value == STREMIO || value == NUVIO || value == AKO ||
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
        NUVIO -> "NUV"
        AKO -> "AKO"
        MOVIEBOX -> "MB"
        else -> "Auto"
    }
}
