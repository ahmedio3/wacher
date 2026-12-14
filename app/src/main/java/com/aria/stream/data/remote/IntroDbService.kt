package com.aria.stream.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * One segment of an episode that can be skipped: an opening, a recap, the
 * credits or a preview. Times are milliseconds from the start of the file; a
 * null start means "from the beginning" and a null end means "until the end".
 */
@JsonClass(generateAdapter = true)
data class IntroDbSegment(
    @Json(name = "start_ms") val startMs: Long? = null,
    @Json(name = "end_ms") val endMs: Long? = null
)

/** TheIntroDB's answer for one movie or one episode of a show. */
@JsonClass(generateAdapter = true)
data class IntroDbResponse(
    @Json(name = "tvdb_id") val tvdbId: Long? = null,
    val type: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val intro: List<IntroDbSegment>? = null,
    val recap: List<IntroDbSegment>? = null,
    val credits: List<IntroDbSegment>? = null,
    val preview: List<IntroDbSegment>? = null
)

/**
 * TheIntroDB v4, keyed by the TMDB id the app already has. It covers films,
 * series and anime in one endpoint and needs no key, but it refuses a request
 * that arrives without a browser User-Agent, so the client sets one.
 */
interface IntroDbService {
    @GET("v4/media")
    suspend fun media(
        @Query("tmdb_id") tmdbId: Int,
        @Query("season") season: Int? = null,
        @Query("episode") episode: Int? = null,
        @Query("duration_ms") durationMs: Long? = null
    ): IntroDbResponse
}
