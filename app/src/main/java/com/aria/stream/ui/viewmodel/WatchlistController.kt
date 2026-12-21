package com.aria.stream.ui.viewmodel

import com.aria.stream.data.local.EpisodeWatchStatusEntity
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.data.repository.MovieRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Watchlist entries and per-episode watched status. Owned by [MovieViewModel]. */
class WatchlistController(
    private val repository: MovieRepository,
    private val scope: CoroutineScope,
    private val defaultStatus: () -> String,
    private val currentLang: () -> String
) {

    fun toggleWatchlist(id: String, title: String, posterPath: String, mediaType: String, rating: Double) {
        scope.launch {
            val existing = repository.getWatchlistById(id)
            val now = System.currentTimeMillis()
            val isVisible = existing?.let { !it.isDeleted } ?: false
            if (existing != null && isVisible) {
                // ضغطة ثانية = soft-delete
                repository.softDeleteWatchlist(id, now)
            } else {
                // upsert (جديد أو معاد تفعيله بعد حذف)
                repository.addToWatchlist(
                    WatchlistEntity(
                        id = id, title = title, posterPath = posterPath,
                        mediaType = mediaType, rating = rating,
                        status = defaultStatus(),
                        isDeleted = false,
                        addedAt = existing?.addedAt ?: now,
                        updatedAt = now
                    )
                )
            }
        }
    }

    fun saveToWatchlistWithStatus(id: String, title: String, posterPath: String, mediaType: String, rating: Double, status: String) {
        scope.launch {
            val existing = repository.getWatchlistById(id)
            val now = System.currentTimeMillis()
            repository.addToWatchlist(
                WatchlistEntity(
                    id = id, title = title, posterPath = posterPath,
                    mediaType = mediaType, rating = rating,
                    status = status,
                    isDeleted = false,
                    addedAt = existing?.addedAt ?: now,
                    updatedAt = now
                )
            )
            // Auto-mark all episodes as watched when TV show set to COMPLETED
            if (status == "COMPLETED" && mediaType == "tv") {
                try {
                    val tvId = id.toIntOrNull()
                    if (tvId != null) {
                        markAllTvEpisodesWatched(tvId, currentLang())
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // Silent fail — user still gets COMPLETED status even if auto-mark fails
                }
            }
        }
    }

    private suspend fun markAllTvEpisodesWatched(tvId: Int, lang: String) {
        // 1. Get TV details for seasons list
        val tvDetails = repository.getTvDetails(tvId, lang)
        val seasons = tvDetails.seasons?.map { it.seasonNumber }?.filter { it > 0 } ?: return
        val now = System.currentTimeMillis()
        val allItems = mutableListOf<EpisodeWatchStatusEntity>()
        // 2. For each season, get episodes and create watched entries
        for (s in seasons) {
            try {
                val seasonDetails = repository.getSeasonDetails(tvId, s, lang)
                val episodes = seasonDetails.episodes ?: continue
                for (ep in episodes) {
                    allItems.add(
                        EpisodeWatchStatusEntity(
                            tmdbId = tvId.toString(),
                            season = s,
                            episode = ep.episodeNumber,
                            watched = true,
                            updatedAt = now
                        )
                    )
                }
            } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                // Skip seasons that fail to load
            }
        }
        if (allItems.isNotEmpty()) {
            repository.upsertEpisodeWatchStatusBatch(allItems)
        }
    }

    fun deleteFromWatchlist(id: String) {
        scope.launch {
            repository.softDeleteWatchlist(id, System.currentTimeMillis())
        }
    }

    fun isItemInWatchlist(id: String): Flow<Boolean> {
        return repository.isItemInWatchlistFlow(id).map { it != null && !it.isDeleted }
    }

    // EPISODE WATCH STATUS
    fun toggleEpisodeWatchStatus(tmdbId: String, season: Int, episode: Int) {
        scope.launch {
            val current = repository.getEpisodeWatchStatus(tmdbId, season, episode)
            val now = System.currentTimeMillis()
            repository.upsertEpisodeWatchStatus(
                EpisodeWatchStatusEntity(
                    tmdbId = tmdbId,
                    season = season,
                    episode = episode,
                    watched = current?.watched != true, // true → false flip
                    updatedAt = now
                )
            )
        }
    }

    fun markAllEpisodesAsWatched(tmdbId: String, season: Int) {
        scope.launch {
            val existingForSeason = withContext(Dispatchers.IO) {
                repository.getEpisodeWatchStatusForSeason(tmdbId, season).first()
            }
            if (existingForSeason.isNotEmpty()) {
                val updated = existingForSeason.map { it.copy(watched = true, updatedAt = System.currentTimeMillis()) }
                repository.upsertEpisodeWatchStatusBatch(updated)
            }
        }
    }

    fun markAllEpisodesAsUnwatched(tmdbId: String, season: Int) {
        scope.launch {
            val existingForSeason = withContext(Dispatchers.IO) {
                repository.getEpisodeWatchStatusForSeason(tmdbId, season).first()
            }
            if (existingForSeason.isNotEmpty()) {
                val updated = existingForSeason.map { it.copy(watched = false, updatedAt = System.currentTimeMillis()) }
                repository.upsertEpisodeWatchStatusBatch(updated)
            }
        }
    }
}
