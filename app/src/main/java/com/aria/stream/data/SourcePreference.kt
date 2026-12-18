package com.aria.stream.data

import android.content.Context

/**
 * Which stream source the player should use. One value for the whole app: the
 * choice made in the player's source pill or in Settings is stored here and is
 * still there after a restart.
 *
 * "auto" means: for anime, the ani-api Arabic sources first (Animeify, then
 * Anime Slayer, then HiAnime), then Stremio, then MovieBox. For everything
 * else the chain is unchanged: Stremio first, MovieBox second.
 */
object SourcePreference {

    const val AUTO = "auto"
    const val ANIMEIFY = "animeify"
    const val SLAYER = "anime_slayer"
    const val HIANIME = "hianime"
    const val STREMIO = "stremio"
    const val AKO = "ako"
    const val NUVIO = "nuvio"
    const val MOVIEBOX = "moviebox"

    private const val FILE = "player_prefs"
    private const val KEY = "stream_source"

    /** Every pickable source, in display order. */
    val options: List<String> = listOf(
        AUTO, ANIMEIFY, SLAYER, HIANIME, STREMIO, NUVIO, AKO, MOVIEBOX
    )

    private fun safe(value: String?): String =
        if (value != null && value in options) value else AUTO

    fun get(context: Context): String = safe(
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, AUTO)
    )

    fun set(context: Context, value: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, safe(value))
            .apply()
    }

    /** Short label for the source pill and the settings row. */
    fun label(value: String): String = when (value) {
        ANIMEIFY -> "AFY"
        SLAYER -> "SLR"
        HIANIME -> "HI"
        STREMIO -> "ST"
        NUVIO -> "NUV"
        AKO -> "AKO"
        MOVIEBOX -> "MB"
        else -> "Auto"
    }
}
