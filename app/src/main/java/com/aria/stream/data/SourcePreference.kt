package com.aria.stream.data

import android.content.Context

/**
 * Default stream source per kind of title, changeable in Settings:
 * anime defaults to Animeify (AFY), everything else to MovieBox (MB).
 * A pick in the player's source pill is for that playback only and does
 * not rewrite these defaults.
 */
object SourcePreference {

    const val ANIMEIFY = "animeify"
    const val HIANIME = "hianime"
    const val STREMIO = "stremio"
    const val MOVIEBOX = "moviebox"

    private const val FILE = "player_prefs"
    private const val KEY_ANIME = "stream_source_anime"
    private const val KEY_OTHER = "stream_source_other"
    // Pre-1.3.3 single app-wide choice, read once as a migration hint.
    private const val KEY_LEGACY = "stream_source"

    /** Pickable defaults for anime, in display order. */
    val animeOptions: List<String> = listOf(ANIMEIFY, HIANIME, STREMIO, MOVIEBOX)

    /** Pickable defaults for movies and non-anime series. */
    val otherOptions: List<String> = listOf(MOVIEBOX, STREMIO)

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun safe(value: String?, options: List<String>, fallback: String): String =
        if (value != null && value in options) value else fallback

    fun getAnime(context: Context): String {
        val p = prefs(context)
        return safe(
            p.getString(KEY_ANIME, null) ?: p.getString(KEY_LEGACY, null),
            animeOptions,
            ANIMEIFY
        )
    }

    fun getOther(context: Context): String {
        val p = prefs(context)
        return safe(
            p.getString(KEY_OTHER, null) ?: p.getString(KEY_LEGACY, null),
            otherOptions,
            MOVIEBOX
        )
    }

    fun get(context: Context, isAnime: Boolean): String =
        if (isAnime) getAnime(context) else getOther(context)

    fun setAnime(context: Context, value: String) {
        prefs(context).edit()
            .putString(KEY_ANIME, safe(value, animeOptions, ANIMEIFY))
            .apply()
    }

    fun setOther(context: Context, value: String) {
        prefs(context).edit()
            .putString(KEY_OTHER, safe(value, otherOptions, MOVIEBOX))
            .apply()
    }

    /** Short label for the source pill and the settings rows. */
    fun label(value: String): String = when (value) {
        ANIMEIFY -> "AFY"
        HIANIME -> "HI"
        STREMIO -> "ST"
        MOVIEBOX -> "MB"
        else -> "MB"
    }
}
