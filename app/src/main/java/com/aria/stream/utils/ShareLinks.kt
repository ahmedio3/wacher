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
    fun webUrl(mediaType: String, id: String): String =
        if (mediaType == "mal") malWebUrl(id.toIntOrNull() ?: 0)
        else "https://$HOST/show/$mediaType/${id.removePrefix("mb_")}"

    /** https://<host>/show/mal/<malId> — only a positive MAL id is shareable. */
    fun malWebUrl(malId: Int): String = "https://$HOST/show/mal/$malId"

    /**
     * aria://ext?provider=<provider>&url=<detail url> — an extension work
     * has no landing page, so the link names the provider and its own
     * detail url; the app opens the same page the sender was on.
     */
    fun extensionUrl(providerName: String, detailUrl: String, title: String = ""): String {
        fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
        return "$SCHEME://ext?provider=${enc(providerName)}&url=${enc(detailUrl)}" +
            if (title.isNotBlank()) "&title=${enc(title)}" else ""
    }

    /**
     * The one deep-link parser, pure so tests can hold it: a share link
     * (https landing page or aria scheme) to the navigation route it
     * opens, or null when it names nothing the app can open.
     *
     * - show/movie|tv/<digits>: short is TMDB, 19-digit is MovieBox.
     * - show/mal/<positive int>: the MAL detail page. Zero, negative,
     *   non-numeric and overflowing ids open nothing.
     * - ext?provider=&url=: an extension detail page, http(s) urls only.
     */
    fun parseDeepLink(
        scheme: String?,
        host: String?,
        pathSegments: List<String>,
        query: Map<String, String> = emptyMap(),
    ): String? {
        if (scheme == SCHEME && host == "ext") {
            val provider = query["provider"]?.takeIf { it.isNotBlank() } ?: return null
            val url = query["url"]?.takeIf {
                it.startsWith("https://") || it.startsWith("http://")
            } ?: return null
            fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
            return "ext_details?provider=${enc(provider)}&url=${enc(url)}" +
                "&title=${enc(query["title"].orEmpty())}&posterUrl="
        }
        val segments: List<String> = when {
            scheme == "https" && (host == HOST || host == "www.$HOST") -> {
                if (pathSegments.getOrNull(0) != "show") return null
                listOf(pathSegments.getOrNull(1) ?: "", pathSegments.getOrNull(2) ?: "")
            }
            scheme == SCHEME && host == "show" ->
                listOf(pathSegments.getOrNull(0) ?: "", pathSegments.getOrNull(1) ?: "")
            else -> return null
        }
        val mediaType = segments[0]
        val id = segments[1]
        if (mediaType == "mal") {
            val malId = id.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return "mal_details/$malId"
        }
        if (mediaType != "movie" && mediaType != "tv") return null
        if (id.isEmpty() || id.length > 19 || !id.all { it.isDigit() }) return null
        // Short numbers are TMDB titles; 19-digit ones are MovieBox subjects.
        return if (isMovieBoxId(id)) "mb_details/$id/$mediaType" else "detail/$id/$mediaType"
    }

    /** intent://show/<movie|tv>/<id>#Intent;scheme=aria;package=...;end */
    fun intentUrl(mediaType: String, id: String): String =
        "intent://show/$mediaType/$id#Intent;scheme=$SCHEME;package=$PACKAGE_NAME;end"

    /**
     * TMDB ids are short numbers; MovieBox subject ids are 19 digits.
     * The player already uses the same rule.
     */
    fun isMovieBoxId(id: String): Boolean = id.length >= 10
}
