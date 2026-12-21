package com.aria.stream.ui.viewmodel

import android.app.Application
import com.aria.stream.data.local.SubtitleDownloadEntity
import com.aria.stream.data.repository.MovieRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Saved subtitle rows: save, select, resolve for the player, delete (with file cleanup). */
class SubtitleDownloadStore(
    private val application: Application,
    private val repository: MovieRepository,
    private val scope: CoroutineScope
) {

    fun saveSubtitleDownload(
        tmdbId: String,
        title: String,
        posterPath: String,
        language: String,
        languageCode: String,
        source: String,
        localFilePath: String,
        mediaType: String = "movie",
        season: Int = 0,
        episode: Int = 0,
        fileName: String = "",
        batchId: String = "",
        mediaId: String = "",
        releaseName: String = "",
        format: String = "",
        fps: Double? = null,
        isSelected: Boolean = true
    ) {
        scope.launch {
            val resolvedMediaId = mediaId.ifBlank {
                if (mediaType == "tv") "${tmdbId}-s${season}-e${episode}" else tmdbId
            }
            // Stable id: re-downloading the same release replaces its row instead
            // of piling up duplicates on every tap.
            val baseId = if (mediaType == "tv") "${tmdbId}_s${season}e${episode}_$languageCode" else "${tmdbId}_$languageCode"
            val signature = "${languageCode}_${source}_${fileName}"
                .lowercase()
                .hashCode()
                .toUInt()
                .toString(16)
            val entity = SubtitleDownloadEntity(
                id = "${baseId}_$signature",
                tmdbId = tmdbId,
                title = title,
                mediaType = mediaType,
                posterPath = posterPath,
                language = language,
                languageCode = languageCode,
                source = source,
                localFilePath = localFilePath,
                season = season,
                episode = episode,
                fileName = fileName,
                batchId = batchId,
                downloadedAt = System.currentTimeMillis(),
                mediaId = resolvedMediaId,
                format = format.ifBlank { localFilePath.substringAfterLast('.', "").lowercase() },
                releaseName = releaseName.ifBlank { fileName },
                fps = fps,
                isSelected = isSelected
            )
            repository.saveSubtitleDownload(entity)
            // Toast removed: unified batch toast is shown via onBatchComplete
        }
    }

    /** Marks a downloaded subtitle as the active one for its media/episode. */
    fun selectSubtitleDownload(id: String) {
        scope.launch {
            repository.selectSubtitleDownload(id)
        }
    }

    /** Room-first subtitle lookup used by the player. */
    suspend fun resolvePlayableSubtitle(
        mediaId: String,
        tmdbId: String,
        season: Int,
        episode: Int
    ): SubtitleDownloadEntity? {
        val row = repository.getPlayableSubtitle(mediaId, tmdbId, season, episode) ?: return null
        if (row.mediaId.isBlank() && mediaId.isNotBlank()) {
            repository.backfillSubtitleMediaId(row.id, mediaId)
        }
        return row
    }

    fun deleteSubtitleDownload(id: String) {
        scope.launch {
            val row = repository.getSubtitleDownload(id) ?: return@launch
            repository.removeSubtitleDownload(id)

            // Delete the row's own file when no other row references it. Only
            // app-private storage is touched, so a legacy/bad path can never
            // remove user files outside the app sandbox.
            if (row.localFilePath.isNotBlank() &&
                repository.countSubtitleRowsByPath(row.localFilePath) == 0
            ) {
                deleteAppPrivateFile(row.localFilePath)
            }

            val mediaId = row.mediaId.ifBlank {
                if (row.mediaType == "tv") "${row.tmdbId}-s${row.season}-e${row.episode}" else row.tmdbId
            }
            val remainingForMedia =
                if (mediaId.isBlank()) 0 else repository.countSubtitlesForMedia(mediaId)

            if (remainingForMedia == 0) {
                // No rows left: also remove the canonical copy, otherwise the
                // player's legacy file scan would keep showing a deleted subtitle.
                withContext(Dispatchers.IO) {
                    SubtitleDownloader.deleteCanonicalPlayerSubtitles(application, mediaId)
                }
            } else if (row.isSelected) {
                // Promote the newest remaining row and refresh the canonical copy
                // the player reads, so deleting the active subtitle switches cleanly.
                val replacement =
                    repository.getPlayableSubtitle(mediaId, row.tmdbId, row.season, row.episode)
                if (replacement != null) {
                    repository.selectSubtitleDownload(replacement.id)
                    val replacementFile = File(replacement.localFilePath)
                    if (replacementFile.isFile) {
                        SubtitleDownloader.copyToCanonicalPlayerPath(
                            application,
                            replacementFile,
                            mediaId
                        )
                    }
                }
            }
        }
    }

    /** Removes a file only when it lives inside the app's private files directory. */
    private fun deleteAppPrivateFile(path: String) {
        try {
            val root = application.filesDir.canonicalFile
            val file = File(path).canonicalFile
            if (file.path.startsWith(root.path + File.separator) && file.isFile) {
                file.delete()
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            }
    }
}
