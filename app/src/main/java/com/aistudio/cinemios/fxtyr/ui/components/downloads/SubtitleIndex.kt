package com.aistudio.cinemios.fxtyr.ui.components.downloads

import androidx.compose.runtime.Immutable
import com.aistudio.cinemios.fxtyr.data.local.DownloadEntity
import com.aistudio.cinemios.fxtyr.data.local.SubtitleDownloadEntity

/**
 * Which downloaded items already have a subtitle, built once per list instead
 * of every row scanning the whole subtitle table. Both lookups mirror the
 * matching the rows used to do themselves: a TV row matches on id + season +
 * episode, a movie row matches on the id alone.
 */
@Immutable
class SubtitleIndex(
    private val episodeKeys: Set<String>,
    private val tmdbIds: Set<String>
) {
    fun hasSubtitle(item: DownloadEntity): Boolean =
        if (item.mediaType == "tv") episodeKeys.contains("${item.mediaId}|${item.season}|${item.episode}")
        else tmdbIds.contains(item.mediaId)
}

fun subtitleIndexOf(subtitles: List<SubtitleDownloadEntity>): SubtitleIndex =
    SubtitleIndex(
        episodeKeys = subtitles.mapTo(HashSet(subtitles.size)) { "${it.tmdbId}|${it.season}|${it.episode}" },
        tmdbIds = subtitles.mapTo(HashSet(subtitles.size)) { it.tmdbId }
    )
