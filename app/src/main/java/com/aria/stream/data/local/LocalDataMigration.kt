package com.aria.stream.data.local

import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.ui.viewmodel.ContinueWatchingStore
import com.aria.stream.ui.viewmodel.LikedShowsStore
import com.aria.stream.ui.viewmodel.MovieBoxOverrideStore
import com.aria.stream.ui.viewmodel.RecentHistoryStore
import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.WorkKeys

/**
 * Phase D migration order: least risky first, statistics last.
 *
 * Recent searches/viewed are small and rebuildable, MovieBox matches and
 * likes are small and user-made, the shelf and the playback positions are
 * what resume depends on, and the watch statistics go last because they
 * carry a cloud mirror that must keep working throughout. Each store
 * migrates behind its own flag and verifies its Room write before setting
 * it; one store failing never blocks the others, and no legacy JSON key is
 * deleted or stopped in this release — deletion waits for two stable
 * releases on Room.
 */
object LocalDataMigration {

    /**
     * Runs every store's Room sync in migration order. Returns the names of
     * the stores that completed, in the order they ran, so tests can hold
     * the order (statistics last) instead of trusting this comment.
     */
    suspend fun runAll(
        recentHistory: RecentHistoryStore,
        movieBoxOverrides: MovieBoxOverrideStore,
        likedShows: LikedShowsStore,
        continueWatching: ContinueWatchingStore,
        watchStats: WatchStatsStore,
        watchlist: MovieRepository? = null
    ): List<String> {
        val done = mutableListOf<String>()
        suspend fun step(name: String, block: suspend () -> Boolean) {
            try {
                if (block()) done.add(name)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e
                CrashReporter.nonFatal(e, "local data migration: $name")
            }
        }

        step("recent") { recentHistory.syncWithRoom() }
        step("moviebox_overrides") { movieBoxOverrides.syncWithRoom() }
        step("liked_shows") { likedShows.syncWithRoom() }
        step("continue_watching") { continueWatching.syncWithRoom() }
        step("playback_positions") {
            PlaybackPositionStore.migrateIfNeeded(continueWatching.continueWatching.value)
        }
        step("watchlist_keys") {
            watchlist?.let { canonicalizeWatchlist(it) } ?: false
        }
        // Last, because of the cloud mirror.
        step("watch_stats") { watchStats.syncWithRoom() }
        return done
    }

    /**
     * Re-keys legacy watchlist rows from the bare TMDB number to the
     * typed `movie:<id>` / `tv:<id>` form, so a film and a series
     * sharing a number stop overwriting each other. Idempotent: a
     * typed row is left alone, and when both forms exist the newer
     * [com.aria.stream.data.local.WatchlistEntity.updatedAt] wins
     * and the other row is removed. Runs every launch; after the
     * first pass there is nothing bare left to move.
     */
    suspend fun canonicalizeWatchlist(repository: MovieRepository): Boolean {
        val rows = repository.getAllWatchlistItems()
        val byId = rows.associateBy { it.id }
        for (row in rows) {
            if (!WorkKeys.isBareTmdbId(row.id)) continue
            if (row.mediaType != "movie" && row.mediaType != "tv") continue
            val key = WorkKeys.keyFor(row.id, row.mediaType)
            val typed = byId[key]
            if (typed == null || row.updatedAt > typed.updatedAt) {
                repository.addToWatchlist(row.copy(id = key))
            }
            repository.hardDeleteWatchlist(row.id)
        }
        return true
    }
}
