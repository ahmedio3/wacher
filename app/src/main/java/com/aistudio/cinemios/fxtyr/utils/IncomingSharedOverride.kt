package com.aistudio.cinemios.fxtyr.utils

/**
 * A MovieBox override that arrived inside a shared link, waiting for the detail
 * screen of that TMDB title to pick it up.
 */
object IncomingSharedOverride {
    data class Payload(
        val tmdbId: String,
        val subjectId: String,
        val season: Int?,
        val episodeOffset: Int?
    )

    @Volatile
    var pending: Payload? = null
}
