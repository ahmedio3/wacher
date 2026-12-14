package com.aria.stream.data.remote

import com.aria.stream.data.local.MovieDao
import com.aria.stream.data.local.SkipSegmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Opening, recap and credits timings from TheIntroDB.
 *
 * Playback never waits on this: the lookup has a short budget of its own, a
 * failure is simply "no segments", and an answer is kept twice — for the session
 * in memory, and on the device in Room. The stored copy is what lets a
 * downloaded episode skip its opening with no network at all.
 */
object SkipSegments {

    private const val TIMEOUT_MS = 5_000L
    private const val MAX_ENTRIES = 200

    private val cache = object : LinkedHashMap<String, IntroDbResponse>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, IntroDbResponse>?): Boolean =
            size > MAX_ENTRIES
    }

    suspend fun load(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        durationMs: Long,
        dao: MovieDao? = null
    ): IntroDbResponse? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext null
        val storedSeason = if (isTv) season else 0
        val storedEpisode = if (isTv) episode else 0
        val key = "$tmdbId-$storedSeason-$storedEpisode"
        synchronized(cache) { cache[key] }?.let { return@withContext it }

        val onDevice = try {
            dao?.skipSegment(tmdbId, storedSeason, storedEpisode)
        } catch (_: Exception) {
            null
        }
        if (onDevice != null) {
            val mapped = onDevice.toResponse()
            synchronized(cache) { cache[key] = mapped }
            return@withContext mapped
        }

        val answer = try {
            withTimeoutOrNull(TIMEOUT_MS) {
                RetrofitClient.introDbService.media(
                    tmdbId = tmdbId,
                    season = if (isTv) season else null,
                    episode = if (isTv) episode else null,
                    durationMs = durationMs.takeIf { it > 1_000L }
                )
            }
        } catch (_: Exception) {
            null
        }
        if (answer != null) {
            synchronized(cache) { cache[key] = answer }
            try {
                dao?.putSkipSegment(answer.toEntity(tmdbId, storedSeason, storedEpisode))
            } catch (_: Exception) {
                // A cache that cannot be written is not worth failing a screen over.
            }
        }
        answer
    }

    private fun SkipSegmentEntity.toResponse(): IntroDbResponse = IntroDbResponse(
        type = if (season == 0 && episode == 0) "movie" else "tv",
        season = season,
        episode = episode,
        intro = segment(introStart, introEnd)?.let { listOf(it) },
        recap = segment(recapStart, recapEnd)?.let { listOf(it) },
        credits = segment(creditsStart, creditsEnd)?.let { listOf(it) }
    )

    private fun segment(start: Long?, end: Long?): IntroDbSegment? =
        if (start == null && end == null) null else IntroDbSegment(startMs = start, endMs = end)

    private fun IntroDbResponse.toEntity(tmdbId: Int, season: Int, episode: Int): SkipSegmentEntity {
        val intro = intro?.firstOrNull()
        val recap = recap?.firstOrNull()
        val credits = credits?.firstOrNull()
        return SkipSegmentEntity(
            tmdbId = tmdbId,
            season = season,
            episode = episode,
            introStart = intro?.startMs,
            introEnd = intro?.endMs,
            recapStart = recap?.startMs,
            recapEnd = recap?.endMs,
            creditsStart = credits?.startMs,
            creditsEnd = credits?.endMs,
            fetchedAt = System.currentTimeMillis()
        )
    }
}
