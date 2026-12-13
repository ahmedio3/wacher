package com.aria.stream.utils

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

    /** Custom scheme that opens the same paths inside the app. */
    const val SCHEME: String = "aria"

    const val PACKAGE_NAME: String = "com.aria.stream"

    /** https://<host>/show/<movie|tv>/<id> */
    fun webUrl(mediaType: String, id: String): String = "https://$HOST/show/$mediaType/$id"

    /** intent://show/<movie|tv>/<id>#Intent;scheme=aria;package=...;end */
    fun intentUrl(mediaType: String, id: String): String =
        "intent://show/$mediaType/$id#Intent;scheme=$SCHEME;package=$PACKAGE_NAME;end"

    /**
     * TMDB ids are short numbers; MovieBox subject ids are 19 digits.
     * The player already uses the same rule.
     */
    fun isMovieBoxId(id: String): Boolean = id.length >= 10
}
