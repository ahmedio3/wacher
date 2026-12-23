package com.aria.stream.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import kotlin.math.roundToLong

/** One AniSkip interval, in seconds from the start of the file. */
@JsonClass(generateAdapter = true)
data class AniSkipInterval(
    val startTime: Double,
    val endTime: Double
)

/** One AniSkip result: an interval plus what kind of segment it is. */
@JsonClass(generateAdapter = true)
data class AniSkipResult(
    val interval: AniSkipInterval,
    val skipType: String,
    val skipId: String? = null,
    val episodeLength: Double? = null
)

/** AniSkip's answer for one episode of one MAL entry. */
@JsonClass(generateAdapter = true)
data class AniSkipResponse(
    val found: Boolean = false,
    val results: List<AniSkipResult>? = null,
    val message: String? = null,
    @Json(name = "statusCode") val statusCode: Int? = null
)

/**
 * AniSkip v2, keyed by the MAL id. Unlike TheIntroDB it needs the episode
 * length up front — a request without `episodeLength` (in seconds) is
 * refused with 400 — because it only returns timings submitted for a file
 * of about that length. An episode nobody submitted answers 404, which the
 * caller treats as "no segments", exactly like any other failure.
 */
interface AniSkipService {
    @GET("v2/skip-times/{malId}/{episode}")
    suspend fun skipTimes(
        @Path("malId") malId: Int,
        @Path("episode") episode: Int,
        @Query("types[]") types: List<String> = SKIP_TYPES,
        @Query("episodeLength") episodeLengthSeconds: Double
    ): AniSkipResponse

    companion object {
        /** Every segment kind the player can offer to skip. */
        val SKIP_TYPES = listOf("op", "ed", "mixed-op", "mixed-ed", "recap")
    }
}

/**
 * AniSkip's answer in the shape the player already consumes, or null when
 * it holds nothing usable. A plain opening/ending wins over the mixed
 * variant of the same segment (the mixed one is only the fallback for
 * episodes where the opening or ending is woven into the episode itself),
 * and an interval that does not run forwards is dropped rather than
 * offered. Seconds become the milliseconds [IntroDbSegment] carries.
 */
fun AniSkipResponse.toIntroDbResponse(episode: Int): IntroDbResponse? {
    if (!found) return null
    val usable = results.orEmpty().filter {
        it.interval.startTime >= 0.0 && it.interval.endTime > it.interval.startTime
    }
    fun pick(vararg skipTypes: String): IntroDbSegment? {
        for (skipType in skipTypes) {
            val hit = usable.firstOrNull { it.skipType == skipType } ?: continue
            return IntroDbSegment(
                startMs = (hit.interval.startTime * 1_000.0).roundToLong(),
                endMs = (hit.interval.endTime * 1_000.0).roundToLong()
            )
        }
        return null
    }
    val intro = pick("op", "mixed-op")
    val credits = pick("ed", "mixed-ed")
    val recap = pick("recap")
    if (intro == null && credits == null && recap == null) return null
    return IntroDbResponse(
        type = "tv",
        season = 1,
        episode = episode,
        intro = intro?.let { listOf(it) },
        recap = recap?.let { listOf(it) },
        credits = credits?.let { listOf(it) }
    )
}
