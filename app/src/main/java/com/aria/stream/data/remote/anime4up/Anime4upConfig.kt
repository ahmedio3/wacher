package com.aria.stream.data.remote.anime4up

/**
 * The one place that decides where Anime4up requests go.
 *
 * Leave [PROXY_BASE] empty to talk to the site directly. Set it to our own
 * origin (a small proxy on the user's own Vercel project) to route every call
 * through a domain that is not blocked on his network, and to take the Origin,
 * Referer and User-Agent guesswork out of the client.
 *
 * The proxy contract the client expects:
 *
 *   GET  {PROXY}/api/a4u/catalog?search=<q>&per_page=<n>&page=<n>
 *        -> the site's own WordPress JSON array, unchanged
 *           (https://animee4up.com/wp-json/wp/v2/anime?...)
 *
 *   GET  {PROXY}/api/a4u/page?url=<urlencoded absolute site url>
 *        -> that page's HTML, unchanged: show page, episode page, player page
 *
 *   POST {PROXY}/api/a4u/servers   (form: url=<urlencoded episode page>, ep, kind, id)
 *        -> the site's own JSON {"play": "https://..."} for that server token
 *
 * Media (the master playlist and the Arabic VTT) still comes straight from the
 * CDN, because the playlist carries a short-lived token and rewriting its
 * segment paths is its own piece of work.
 */
object Anime4upConfig {

    /** Empty = direct. Example: "https://aria-a4u.vercel.app". */
    const val PROXY_BASE: String = "https://wacher-app.vercel.app"

    /** The site rotates domains; these are the ones that answered last. */
    val SITE_BASES: List<String> = listOf("https://animee4up.com", "https://4q.tjucnpr.shop")
}
