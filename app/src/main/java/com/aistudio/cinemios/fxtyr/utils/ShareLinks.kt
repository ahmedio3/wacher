package com.aistudio.cinemios.fxtyr.utils

/**
 * One place for every share link the app produces.
 *
 * HOST is the share landing page. When the real domain is ready, change it here
 * only: the web page, the deep-link filter in MainActivity and the share text all
 * read from this object.
 */
object ShareLinks {
    /** Share landing site (host only, no scheme). */
    const val HOST: String = "wacher-app.vercel.app"

    /** Old host, still accepted so links shared before the switch keep opening the app. */
    const val LEGACY_HOST: String = "watchera.com"

    /** Custom scheme that opens the same paths inside the app. */
    const val SCHEME: String = "wacher"

    /** Legacy scheme kept so older links keep working. */
    const val LEGACY_SCHEME: String = "cinemios"

    const val PACKAGE_NAME: String = "com.aistudio.cinemios.fxtyr"

    /** https://<host>/show/<movie|tv>/<id>[?mb=<subjectId>&mbs=<season>&mbo=<offset>] */
    fun webUrl(
        mediaType: String,
        id: String,
        mb: String? = null,
        season: Int? = null,
        episodeOffset: Int? = null
    ): String {
        val base = "https://$HOST/show/$mediaType/$id"
        if (mb.isNullOrBlank()) return base
        val params = mutableListOf("mb=$mb")
        season?.let { params += "mbs=$it" }
        if (episodeOffset != null && episodeOffset != 0) params += "mbo=$episodeOffset"
        return "$base?${params.joinToString("&")}"
    }

    /** intent://show/<movie|tv>/<id>#Intent;scheme=wacher;package=...;end */
    fun intentUrl(mediaType: String, id: String): String =
        "intent://show/$mediaType/$id#Intent;scheme=$SCHEME;package=$PACKAGE_NAME;end"

    /**
     * TMDB ids are short numbers; MovieBox subject ids are 19 digits.
     * The player already uses the same rule.
     */
    fun isMovieBoxId(id: String): Boolean = id.length >= 10
}
