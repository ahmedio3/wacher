package com.aria.stream.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * Access to the phase D tables: the stores that migrated from
 * SharedPreferences JSON to Room in 1.3.98.
 *
 * The lists behind these tables are small and always rewritten whole by
 * their stores, so each store gets a transactional replace-all instead of
 * fine-grained updates that could leave the table half in one state and
 * half in another.
 */
@Dao
interface LocalDataDao {

    // ---- Recent searches ----
    @Query("SELECT * FROM recent_searches ORDER BY position ASC")
    suspend fun allRecentSearches(): List<RecentSearchEntity>

    @Query("DELETE FROM recent_searches")
    suspend fun clearRecentSearches()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecentSearches(items: List<RecentSearchEntity>)

    @Transaction
    suspend fun replaceRecentSearches(items: List<RecentSearchEntity>) {
        clearRecentSearches()
        insertRecentSearches(items)
    }

    // ---- Recently viewed ----
    @Query("SELECT * FROM recent_viewed ORDER BY position ASC")
    suspend fun allRecentViewed(): List<RecentViewedEntity>

    @Query("DELETE FROM recent_viewed")
    suspend fun clearRecentViewed()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecentViewed(items: List<RecentViewedEntity>)

    @Transaction
    suspend fun replaceRecentViewed(items: List<RecentViewedEntity>) {
        clearRecentViewed()
        insertRecentViewed(items)
    }

    // ---- MovieBox overrides ----
    @Query("SELECT * FROM moviebox_overrides")
    suspend fun allMovieBoxOverrides(): List<MovieBoxOverrideEntity>

    @Query("DELETE FROM moviebox_overrides")
    suspend fun clearMovieBoxOverrides()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMovieBoxOverrides(items: List<MovieBoxOverrideEntity>)

    @Transaction
    suspend fun replaceMovieBoxOverrides(items: List<MovieBoxOverrideEntity>) {
        clearMovieBoxOverrides()
        insertMovieBoxOverrides(items)
    }

    // ---- Liked shows ----
    @Query("SELECT * FROM liked_shows ORDER BY likedAt DESC")
    suspend fun allLikedShows(): List<LikedShowEntity>

    @Query("DELETE FROM liked_shows")
    suspend fun clearLikedShows()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLikedShows(items: List<LikedShowEntity>)

    @Transaction
    suspend fun replaceLikedShows(items: List<LikedShowEntity>) {
        clearLikedShows()
        insertLikedShows(items)
    }

    // ---- Continue watching ----
    @Query("SELECT * FROM continue_watching ORDER BY updatedAt DESC")
    suspend fun allContinueWatching(): List<ContinueWatchingEntity>

    @Query("DELETE FROM continue_watching")
    suspend fun clearContinueWatching()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContinueWatching(items: List<ContinueWatchingEntity>)

    @Transaction
    suspend fun replaceContinueWatching(items: List<ContinueWatchingEntity>) {
        clearContinueWatching()
        insertContinueWatching(items)
    }

    // ---- Playback positions (the one pos/dur source of truth) ----
    @Query("SELECT * FROM playback_positions")
    suspend fun allPlaybackPositions(): List<PlaybackPositionEntity>

    @Query("SELECT COUNT(*) FROM playback_positions")
    suspend fun countPlaybackPositions(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaybackPosition(item: PlaybackPositionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaybackPositions(items: List<PlaybackPositionEntity>)

    // ---- Work descriptions (reopen / re-resolve identity) ----
    @Query("SELECT * FROM work_refs WHERE parentId = :parentId LIMIT 1")
    suspend fun workRef(parentId: String): WorkRefEntity?

    @Query("SELECT * FROM work_refs")
    suspend fun allWorkRefs(): List<WorkRefEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkRef(item: WorkRefEntity)

    // ---- Watch statistics ----
    @Query("SELECT * FROM watch_stats_totals WHERE id = 1 LIMIT 1")
    suspend fun watchStatsTotals(): WatchStatsTotalsEntity?

    @Query("SELECT * FROM watch_stats_days")
    suspend fun allWatchStatsDays(): List<WatchStatsDayEntity>

    @Query("SELECT * FROM watch_stats_titles")
    suspend fun allWatchStatsTitles(): List<WatchStatsTitleEntity>

    @Query("SELECT * FROM watch_stats_episodes")
    suspend fun allWatchStatsEpisodes(): List<WatchStatsEpisodeEntity>

    @Query("SELECT * FROM watch_stats_sessions ORDER BY rowId ASC")
    suspend fun allWatchStatsSessions(): List<WatchStatsSessionEntity>

    @Query("DELETE FROM watch_stats_totals")
    suspend fun clearWatchStatsTotals()

    @Query("DELETE FROM watch_stats_days")
    suspend fun clearWatchStatsDays()

    @Query("DELETE FROM watch_stats_titles")
    suspend fun clearWatchStatsTitles()

    @Query("DELETE FROM watch_stats_episodes")
    suspend fun clearWatchStatsEpisodes()

    @Query("DELETE FROM watch_stats_sessions")
    suspend fun clearWatchStatsSessions()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchStatsTotals(item: WatchStatsTotalsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchStatsDays(items: List<WatchStatsDayEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchStatsTitles(items: List<WatchStatsTitleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchStatsEpisodes(items: List<WatchStatsEpisodeEntity>)

    @Insert
    suspend fun insertWatchStatsSessions(items: List<WatchStatsSessionEntity>)

    /**
     * Rewrites every statistics table from one decomposed blob, atomically:
     * a crash mid-write leaves either the whole old state or the whole new
     * one, never totals from one moment and sessions from another.
     */
    @Transaction
    suspend fun replaceWatchStats(tables: WatchStatsTables.Data) {
        clearWatchStatsTotals()
        clearWatchStatsDays()
        clearWatchStatsTitles()
        clearWatchStatsEpisodes()
        clearWatchStatsSessions()
        insertWatchStatsTotals(tables.totals)
        insertWatchStatsDays(tables.days)
        insertWatchStatsTitles(tables.titles)
        insertWatchStatsEpisodes(tables.episodes)
        insertWatchStatsSessions(tables.sessions)
    }
}
