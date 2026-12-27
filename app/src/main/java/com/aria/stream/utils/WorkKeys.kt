package com.aria.stream.utils

/**
 * Typed watchlist keys for TMDB works.
 *
 * TMDB movie and TV ids come from separate namespaces, so the same
 * number can be both a film and a series. A watchlist row keyed by
 * the bare number alone lets one overwrite (or toggle off) the
 * other, so TMDB rows are keyed `movie:<id>` / `tv:<id>` instead.
 *
 * Only a bare all-digit id shorter than 10 digits is a TMDB id here:
 * a longer digit string is a MovieBox subject id, and `mb_…`,
 * `ext_…` / `ext_mal…` ids already name their own namespace. Those,
 * and any id whose media type is unknown, pass through unchanged.
 * Every function is idempotent: a typed key stays itself.
 */
object WorkKeys {

    /** A bare TMDB id: digits only, short enough not to be a MovieBox subject. */
    fun isBareTmdbId(id: String): Boolean =
        id.isNotEmpty() && id.length < 10 && id.all { it.isDigit() }

    /** Already a typed TMDB key (`movie:<id>` or `tv:<id>`). */
    fun isTyped(id: String): Boolean {
        val raw = when {
            id.startsWith("movie:") -> id.removePrefix("movie:")
            id.startsWith("tv:") -> id.removePrefix("tv:")
            else -> return false
        }
        return isBareTmdbId(raw)
    }

    /**
     * The watchlist key for [id] of [mediaType]. Types only a bare
     * TMDB id with a known type; everything else is returned as-is.
     */
    fun keyFor(id: String, mediaType: String): String {
        val trimmed = id.trim()
        if (isTyped(trimmed)) return trimmed
        if (!isBareTmdbId(trimmed)) return trimmed
        return if (mediaType == "movie" || mediaType == "tv") {
            "$mediaType:$trimmed"
        } else {
            trimmed
        }
    }

    /** The id without its type prefix; untyped ids pass through. */
    fun rawId(id: String): String {
        val trimmed = id.trim()
        return if (isTyped(trimmed)) trimmed.substringAfter(':') else trimmed
    }

    /**
     * Whether a watchlist row ([rowId] with its stored [rowType]) is
     * the work [id] of [mediaType]. Tolerates a legacy row still
     * keyed by the bare TMDB number, but only when its stored type
     * matches, so a legacy film row never claims the series that
     * shares its number.
     */
    fun matches(rowId: String, rowType: String, id: String, mediaType: String): Boolean {
        if (rowId == keyFor(id, mediaType)) return true
        if (!isBareTmdbId(rowId) || rowId != rawId(id)) return false
        if (mediaType != "movie" && mediaType != "tv") return false
        if (isTyped(id) && !id.startsWith("$mediaType:")) return false
        return rowType == mediaType
    }
}
