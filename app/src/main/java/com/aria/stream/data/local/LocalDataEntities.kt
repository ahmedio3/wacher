package com.aria.stream.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room tables for the stores that used to live as JSON blobs in
 * SharedPreferences (phase D migration, 1.3.98).
 *
 * The legacy JSON keys are neither deleted nor stopped in this release: every
 * store dual-writes its JSON mirror and dual-reads behind a migration flag,
 * so rolling back to the previous build loses nothing. The JSON keys go away
 * only after two stable releases on Room.
 */

/** One recent search query; [position] keeps the newest-first order. */
@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey val query: String,
    val position: Int
)

/** One recently viewed title; [position] keeps the newest-first order. */
@Entity(tableName = "recent_viewed")
data class RecentViewedEntity(
    @PrimaryKey val id: String,
    val title: String,
    val posterPath: String,
    val mediaType: String,
    val year: String,
    val rating: Double,
    val isMovieBox: Boolean,
    val viewedAt: Long,
    val position: Int
)

/** A MovieBox title picked by hand for one TMDB title, keyed by the TMDB id. */
@Entity(tableName = "moviebox_overrides")
data class MovieBoxOverrideEntity(
    @PrimaryKey val parentId: String,
    val subjectId: String,
    val title: String,
    val posterUrl: String,
    val type: String,
    val seasonOverride: Int?,
    val episodeOffset: Int,
    val createdAt: Long
)

/** Local mirror of one liked title (the cloud documents carry no title). */
@Entity(tableName = "liked_shows")
data class LikedShowEntity(
    @PrimaryKey val mediaKey: String,
    val tmdbId: String,
    val mediaType: String,
    val title: String,
    val posterPath: String,
    val likedAt: Long
)

/** One resumable entry on the continue-watching shelf. */
@Entity(tableName = "continue_watching")
data class ContinueWatchingEntity(
    @PrimaryKey val id: String,
    val parentId: String,
    val title: String,
    val episodeTitle: String,
    val posterPath: String,
    val imagePath: String,
    val mediaType: String,
    val season: Int,
    val episode: Int,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val localFilePath: String,
    val isMovieBox: Boolean
)

/**
 * The one source of truth for where playback stopped, per media id.
 *
 * This replaces the split that existed before: the continue-watching shelf
 * carried a position for its twelve entries while `pos_`/`dur_` keys in
 * player_prefs carried one for everything the player opened, and the
 * download rows read the second copy. Both now read and write here; the
 * legacy keys are still mirrored this release for rollback safety.
 */
@Entity(tableName = "playback_positions")
data class PlaybackPositionEntity(
    @PrimaryKey val mediaId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
)

/** Watch-statistics totals; a single row, id always 1. */
@Entity(tableName = "watch_stats_totals")
data class WatchStatsTotalsEntity(
    @PrimaryKey val id: Int,
    val totalMs: Long,
    val totalEpisodes: Int
)

/** One 06:00-to-06:00 day of watching. */
@Entity(tableName = "watch_stats_days")
data class WatchStatsDayEntity(
    @PrimaryKey val dayKey: String,
    val watchedMs: Long,
    val episodes: Int
)

/** Per-title watch totals, keyed by the parent title. */
@Entity(tableName = "watch_stats_titles")
data class WatchStatsTitleEntity(
    @PrimaryKey val mediaKey: String,
    val title: String,
    val mediaType: String,
    val posterPath: String,
    val episodes: Int,
    val watchedMs: Long,
    val lastWatchedAt: Long
)

/** Episodes already counted as completed, with the day they completed on. */
@Entity(tableName = "watch_stats_episodes")
data class WatchStatsEpisodeEntity(
    @PrimaryKey val mediaId: String,
    val dayKey: String
)

/**
 * One stretch of watching in the log. [rowId] preserves the oldest-first
 * order the JSON blob kept, so composing the blob back is lossless.
 */
@Entity(tableName = "watch_stats_sessions")
data class WatchStatsSessionEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0L,
    val mediaId: String,
    val title: String,
    val parentKey: String,
    val mediaType: String,
    val season: Int,
    val episode: Int,
    val posterPath: String,
    val openedAt: Long,
    val endedAt: Long,
    val watchedMs: Long,
    val completed: Boolean,
    val source: String,
    val quality: String,
    val ttffMs: Long,
    val failedUrl: String,
    val failedReason: String
)
