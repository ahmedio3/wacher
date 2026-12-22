package com.aria.stream.data

import android.content.Context
import com.aria.stream.utils.PrefsKeys

/**
 * Default stream source per kind of title, changeable in Settings:
 * anime defaults to Animeify (AFY), everything else to MovieBox (MB).
 * A pick in the player's source pill is for that playback only and does
 * not rewrite these defaults.
 */
object SourcePreference {

    const val ANIMEIFY = "animeify"
    const val ANIME3RB = "anime3rb"
    const val HIANIME = "hianime"
    const val STREMIO = "stremio"
    const val MOVIEBOX = "moviebox"


    /** Pickable defaults for anime, in display order. */
    val animeOptions: List<String> = listOf(ANIMEIFY, ANIME3RB, HIANIME, STREMIO, MOVIEBOX)

    /** Pickable defaults for movies and non-anime series. */
    val otherOptions: List<String> = listOf(MOVIEBOX, STREMIO)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PrefsKeys.FILE_PLAYER, Context.MODE_PRIVATE)

    private fun safe(value: String?, options: List<String>, fallback: String): String =
        if (value != null && value in options) value else fallback

    fun getAnime(context: Context): String {
        val p = prefs(context)
        return safe(
            p.getString(PrefsKeys.STREAM_SOURCE_ANIME, null) ?: p.getString(PrefsKeys.STREAM_SOURCE_LEGACY, null),
            animeOptions,
            ANIMEIFY
        )
    }

    fun getOther(context: Context): String {
        val p = prefs(context)
        return safe(
            p.getString(PrefsKeys.STREAM_SOURCE_OTHER, null) ?: p.getString(PrefsKeys.STREAM_SOURCE_LEGACY, null),
            otherOptions,
            MOVIEBOX
        )
    }

    fun get(context: Context, isAnime: Boolean): String =
        if (isAnime) getAnime(context) else getOther(context)

    fun setAnime(context: Context, value: String) {
        prefs(context).edit()
            .putString(PrefsKeys.STREAM_SOURCE_ANIME, safe(value, animeOptions, ANIMEIFY))
            .apply()
    }

    fun setOther(context: Context, value: String) {
        prefs(context).edit()
            .putString(PrefsKeys.STREAM_SOURCE_OTHER, safe(value, otherOptions, MOVIEBOX))
            .apply()
    }

    /** Short label for the source pill and the settings rows. */
    fun label(value: String): String = when (value) {
        ANIMEIFY -> "AFY"
        ANIME3RB -> "A3R"
        HIANIME -> "HI"
        STREMIO -> "ST"
        MOVIEBOX -> "MB"
        else -> "MB"
    }
}
