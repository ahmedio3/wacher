package com.aria.stream.data

import android.content.Context
import com.aria.stream.data.remote.rules.RulesCatalog
import com.aria.stream.utils.PrefsKeys

/**
 * Default stream source per kind of title, changeable in Settings:
 * anime defaults to Animeify (AFY), everything else to MovieBox (MB).
 * A pick in the player's source pill is for that playback only and does
 * not rewrite these defaults.
 *
 * Rule-driven sources join the pickable lists from the remote catalog
 * (aria-source-rules), so publishing a rules file is enough for a new
 * source to appear here, in search, and in the player picker.
 */
object SourcePreference {

    const val ANIMEIFY = "animeify"
    const val HIANIME = "hianime"
    const val STREMIO = "stremio"
    const val MOVIEBOX = "moviebox"

    /** Pickable defaults for anime, in display order. */
    val animeOptions: List<String>
        get() = (listOf(ANIMEIFY) +
            RulesCatalog.sources.value.filter { it.servesAnime }.map { it.id } +
            listOf(HIANIME, STREMIO, MOVIEBOX)).distinct()

    /** Pickable defaults for movies and non-anime series. */
    val otherOptions: List<String>
        get() = (listOf(MOVIEBOX) +
            RulesCatalog.sources.value.filter { it.servesOther }.map { it.id } +
            listOf(STREMIO)).distinct()

    /** Every pickable source, for the player picker. */
    val allOptions: List<String>
        get() = (animeOptions + otherOptions).distinct()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PrefsKeys.FILE_PLAYER, Context.MODE_PRIVATE)

    private val RULE_SOURCE_ID = Regex("[a-z0-9][a-z0-9_-]{1,40}")

    /**
     * A stored pick is honoured when it is a built-in option or a
     * well-formed rule-source id, even if the catalog has not loaded
     * into memory yet. Validating only against the in-memory catalog
     * silently rewrote an A3R pick back to the default.
     */
    private fun safe(value: String?, options: List<String>, fallback: String): String =
        if (value != null && (value in options || RULE_SOURCE_ID.matches(value))) {
            value
        } else {
            fallback
        }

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
        HIANIME -> "HI"
        STREMIO -> "ST"
        MOVIEBOX -> "MB"
        else -> RulesCatalog.source(value)?.shortName ?: value.uppercase().take(8)
    }

    /** Full name with its short label, for settings rows. */
    fun displayName(value: String): String = when (value) {
        ANIMEIFY -> "Animeify (AFY)"
        HIANIME -> "HiAnime (HI)"
        STREMIO -> "Stremio (ST)"
        MOVIEBOX -> "MovieBox (MB)"
        else -> RulesCatalog.source(value)?.let { "${it.name} (${it.shortName})" } ?: value
    }

    /** One-line description under a settings source row. */
    fun description(value: String): String = when (value) {
        ANIMEIFY -> "Animeify • ترجمة عربية"
        HIANIME -> "HiAnime • ترجمة إنجليزية"
        STREMIO -> "Stremio"
        MOVIEBOX -> "MovieBox"
        else -> RulesCatalog.source(value)?.description?.ifBlank { null }
            ?: RulesCatalog.source(value)?.name ?: value
    }
}
