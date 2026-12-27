package com.aria.stream.utils

/**
 * Which detail page one parent id belongs to.
 *
 * Parent ids arrive from every list the app keeps — watchlist,
 * continue watching, liked, statistics, downloads, recently viewed —
 * and each list historically guessed the page its own way, which is
 * how a MovieBox subject id ended up unopenable from statistics and
 * an extension work opened as a TMDB title with a hashed id. This is
 * the one guess, pure so it can be held by tests:
 *
 * - `movie:<id>` / `tv:<id>` is a typed TMDB watchlist key; the
 *   page's own id is the bare number after the prefix.
 * - `ext_mal<id>` is a MAL work.
 * - `mb_<subjectId>` is a MovieBox work (the watchlist form).
 * - `ext_<hash>` is an extension work; reopening it needs the saved
 *   work description (provider + detail url), so the caller looks
 *   that up before navigating.
 * - A long all-digit id is a MovieBox subject id (19 digits); a short
 *   one is a TMDB id. Statistics, continue watching and downloads
 *   store MovieBox works under the bare subject id.
 * - Anything else is unknown until a saved work description names
 *   its kind.
 */
object WorkRouting {

    enum class Kind { MAL, MOVIEBOX, TMDB, EXTENSION, UNKNOWN }

    /** [id] is the page's own id: MAL number, subject id, TMDB id, or parent id. */
    data class Route(val kind: Kind, val id: String)

    fun routeFor(parentId: String, savedKind: String? = null): Route {
        val id = parentId.trim()
        if (id.isEmpty()) return Route(Kind.UNKNOWN, id)
        when {
            WorkKeys.isTyped(id) -> return Route(Kind.TMDB, WorkKeys.rawId(id))
            id.startsWith("ext_mal") -> {
                // Negative ids are Kitsu-only works; they still open
                // their MAL page (which reads them back from Kitsu).
                val malId = id.removePrefix("ext_mal")
                if (malId.toIntOrNull()?.let { it != 0 } == true) {
                    return Route(Kind.MAL, malId)
                }
            }
            id.startsWith("mb_") -> {
                val subjectId = id.removePrefix("mb_")
                if (subjectId.isNotEmpty()) return Route(Kind.MOVIEBOX, subjectId)
            }
            id.startsWith("ext_") -> return Route(Kind.EXTENSION, id)
            id.all { it.isDigit() } -> {
                return if (ShareLinks.isMovieBoxId(id)) {
                    Route(Kind.MOVIEBOX, id)
                } else {
                    Route(Kind.TMDB, id)
                }
            }
        }
        // The id alone says nothing; a saved description may.
        return when (savedKind) {
            "mal" -> Route(Kind.MAL, id)
            "moviebox" -> Route(Kind.MOVIEBOX, id.removePrefix("mb_"))
            "tmdb" -> Route(Kind.TMDB, id)
            "extension" -> Route(Kind.EXTENSION, id)
            else -> Route(Kind.UNKNOWN, id)
        }
    }

    /** The work-description kind for a parent id, for writers that only have the id. */
    fun kindNameFor(parentId: String): String = when (routeFor(parentId).kind) {
        Kind.MAL -> "mal"
        Kind.MOVIEBOX -> "moviebox"
        Kind.TMDB -> "tmdb"
        Kind.EXTENSION -> "extension"
        Kind.UNKNOWN -> ""
    }
}
