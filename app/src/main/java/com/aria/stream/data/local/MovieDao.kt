package com.aria.stream.data.local

import androidx.room.*
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MovieDao {
    // ---- Watchlist ----
    @Query("SELECT * FROM watchlist WHERE isDeleted = 0 ORDER BY addedAt DESC")
    fun getWatchlist(): Flow<List<WatchlistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchlist(item: WatchlistEntity)

    @Query("UPDATE watchlist SET isDeleted = 1, updatedAt = :now WHERE id = :id")
    suspend fun softDeleteWatchlistById(id: String, now: Long = System.currentTimeMillis())

    // Hard delete, for retiring a legacy bare-id row once its typed
    // replacement exists; user removals stay soft deletes above.
    @Query("DELETE FROM watchlist WHERE id = :id")
    suspend fun deleteWatchlistById(id: String)

    @Query("SELECT * FROM watchlist WHERE id = :id LIMIT 1")
    fun getWatchlistByIdFlow(id: String): Flow<WatchlistEntity?>

    @Query("SELECT * FROM watchlist WHERE id = :id LIMIT 1")
    suspend fun getWatchlistById(id: String): WatchlistEntity?

    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    suspend fun getAllWatchlistItems(): List<WatchlistEntity>

    // ---- Downloads ----
    @Query("SELECT * FROM downloads ORDER BY addedAt DESC")
    fun getDownloads(): Flow<List<DownloadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(item: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownloadById(id: String)

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getDownloadById(id: String): DownloadEntity?

    // ---- Subtitle downloads ----
    @Query("SELECT * FROM subtitle_downloads ORDER BY downloadedAt DESC")
    fun getSubtitleDownloads(): Flow<List<SubtitleDownloadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubtitleDownload(item: SubtitleDownloadEntity)

    @Query("DELETE FROM subtitle_downloads WHERE id = :id")
    suspend fun deleteSubtitleDownload(vararg id: String)

    @Query("SELECT * FROM subtitle_downloads WHERE id = :id LIMIT 1")
    suspend fun getSubtitleDownloadById(id: String): SubtitleDownloadEntity?

    @Query("SELECT * FROM subtitle_downloads WHERE isSelected = 1 AND mediaId = :mediaId AND localFilePath != '' ORDER BY downloadedAt DESC LIMIT 1")
    suspend fun getSelectedSubtitleForMedia(mediaId: String): SubtitleDownloadEntity?

    @Query("SELECT * FROM subtitle_downloads WHERE isSelected = 1 AND tmdbId = :tmdbId AND season = :season AND episode = :episode AND localFilePath != '' ORDER BY downloadedAt DESC LIMIT 1")
    suspend fun getSelectedSubtitleForEpisode(tmdbId: String, season: Int, episode: Int): SubtitleDownloadEntity?

    // Fallback for rows saved before selection existed (or imported rows).
    @Query("SELECT * FROM subtitle_downloads WHERE mediaId = :mediaId AND localFilePath != '' ORDER BY downloadedAt DESC LIMIT 1")
    suspend fun getLatestSubtitleForMedia(mediaId: String): SubtitleDownloadEntity?

    @Query("SELECT * FROM subtitle_downloads WHERE tmdbId = :tmdbId AND season = :season AND episode = :episode AND localFilePath != '' ORDER BY downloadedAt DESC LIMIT 1")
    suspend fun getLatestSubtitleForEpisode(tmdbId: String, season: Int, episode: Int): SubtitleDownloadEntity?

    @Query("SELECT COUNT(*) FROM subtitle_downloads WHERE mediaId = :mediaId")
    suspend fun countSubtitlesForMedia(mediaId: String): Int

    @Query("SELECT COUNT(*) FROM subtitle_downloads WHERE localFilePath = :path")
    suspend fun countSubtitleRowsByPath(path: String): Int

    @Query("UPDATE subtitle_downloads SET isSelected = 0 WHERE mediaId = :mediaId OR (tmdbId = :tmdbId AND season = :season AND episode = :episode)")
    suspend fun clearSubtitleSelection(mediaId: String, tmdbId: String, season: Int, episode: Int)

    @Query("UPDATE subtitle_downloads SET isSelected = 1 WHERE id = :id")
    suspend fun selectSubtitleDownload(id: String)

    @Query("UPDATE subtitle_downloads SET mediaId = :mediaId WHERE id = :id AND mediaId = ''")
    suspend fun backfillSubtitleMediaId(id: String, mediaId: String)

    @Transaction
    suspend fun saveSelectedSubtitle(item: SubtitleDownloadEntity) {
        if (item.isSelected) {
            clearSubtitleSelection(item.mediaId, item.tmdbId, item.season, item.episode)
        }
        insertSubtitleDownload(item)
    }

    @Transaction
    suspend fun selectSubtitleById(id: String) {
        val item = getSubtitleDownloadById(id) ?: return
        clearSubtitleSelection(item.mediaId, item.tmdbId, item.season, item.episode)
        selectSubtitleDownload(id)
    }

    // ---- Episode Watch Status ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeWatchStatus(item: EpisodeWatchStatusEntity)

    @Query("SELECT * FROM episode_watch_status WHERE tmdbId = :tmdbId AND season = :season")
    fun getEpisodeWatchStatusForSeason(tmdbId: String, season: Int): Flow<List<EpisodeWatchStatusEntity>>

    @Query("SELECT * FROM episode_watch_status WHERE tmdbId = :tmdbId AND season = :season AND episode = :episode LIMIT 1")
    suspend fun getEpisodeWatchStatus(tmdbId: String, season: Int, episode: Int): EpisodeWatchStatusEntity?

    @Query("SELECT COUNT(*) FROM episode_watch_status WHERE tmdbId = :tmdbId AND watched = 1")
    fun getWatchedCountForTvShow(tmdbId: String): Flow<Int>

    @Query("SELECT * FROM episode_watch_status ORDER BY tmdbId, season, episode")
    suspend fun getAllEpisodeWatchStatus(): List<EpisodeWatchStatusEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeWatchStatusBatch(items: List<EpisodeWatchStatusEntity>)

    // ---- Season metadata cache (offline fallback for totals) ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSeasonMeta(items: List<SeasonMetaEntity>)

    @Query("SELECT * FROM season_meta WHERE tmdbId = :id")
    suspend fun getSeasonMeta(id: Int): List<SeasonMetaEntity>

    // ---- Saved images (posters/backdrops from detail pages) ----
    @Query("SELECT * FROM saved_images ORDER BY savedAt DESC")
    fun getSavedImages(): Flow<List<SavedImageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedImage(item: SavedImageEntity)

    @Query("DELETE FROM saved_images WHERE id = :id")
    suspend fun deleteSavedImageById(id: String)

    // ---- Anime filler cache (animefillerlist.com, one fetch per show) ----
    @Query("SELECT * FROM filler_shows WHERE tmdbId = :tmdbId LIMIT 1")
    suspend fun fillerShow(tmdbId: Int): FillerShowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFillerShow(item: FillerShowEntity)

    @Query("SELECT * FROM filler_episodes WHERE tmdbId = :tmdbId")
    suspend fun fillerEpisodes(tmdbId: Int): List<FillerEpisodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFillerEpisodes(items: List<FillerEpisodeEntity>)

    // ---- Skip segments (TheIntroDB, kept so offline playback can skip too) ----
    @Query("SELECT * FROM skip_segments WHERE tmdbId = :tmdbId AND season = :season AND episode = :episode LIMIT 1")
    suspend fun skipSegment(tmdbId: Int, season: Int, episode: Int): SkipSegmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSkipSegment(item: SkipSegmentEntity)

}

