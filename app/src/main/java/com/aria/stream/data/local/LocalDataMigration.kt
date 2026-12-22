package com.aria.stream.data.local

import com.aria.stream.ui.viewmodel.ContinueWatchingStore
import com.aria.stream.ui.viewmodel.LikedShowsStore
import com.aria.stream.ui.viewmodel.MovieBoxOverrideStore
import com.aria.stream.ui.viewmodel.RecentHistoryStore
import com.aria.stream.utils.CrashReporter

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
        watchStats: WatchStatsStore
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
        // Last, because of the cloud mirror.
        step("watch_stats") { watchStats.syncWithRoom() }
        return done
    }
}
