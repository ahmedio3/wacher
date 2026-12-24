package com.aria.stream.ui.components.episode

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.remote.TmdbSeason

/**
 * Everything the app marks on one episode, decided once and drawn the same way on
 * every surface: the series screen, the player's portrait tab, the player's
 * landscape drawer and the downloads series page.
 */
data class EpisodeIndicators(
    val downloaded: Boolean = false,
    val subtitle: Boolean = false,
    /** "filler", "mixed" or null. Null draws nothing. */
    val fillerKind: String? = null
)

/** The absolute episode number the filler list uses, from a season's own numbering. */
fun absoluteEpisodeNumber(episodesBeforeSeason: Int, episodeNumber: Int): Int =
    episodesBeforeSeason + episodeNumber

fun fillerKindAt(
    fillerByAbsolute: Map<Int, String>,
    episodesBeforeSeason: Int,
    episodeNumber: Int
): String? = fillerByAbsolute[absoluteEpisodeNumber(episodesBeforeSeason, episodeNumber)]

/**
 * How many episodes come before [seasonNumber] in animefillerlist's numbering.
 *
 * The site counts one continuous run of regular episodes; specials (season 0) are
 * not part of it. Counting them shifted every tag in the player by four episodes
 * on Bleach, so they are excluded here — once, for every screen that shows a tag.
 */
fun fillerEpisodesBefore(seasons: List<TmdbSeason>, seasonNumber: Int): Int =
    seasons.filter { it.seasonNumber in 1 until seasonNumber }.sumOf { it.episodeCount ?: 0 }

/** The filler kind of one episode of a season, numbered the way the site numbers them. */
fun fillerKindForSeason(
    fillerByAbsolute: Map<Int, String>,
    seasons: List<TmdbSeason>,
    seasonNumber: Int,
    episodeNumber: Int
): String? = fillerKindAt(
    fillerByAbsolute,
    fillerEpisodesBefore(seasons, seasonNumber),
    episodeNumber
)

@Composable
fun EpisodeBadges(
    indicators: EpisodeIndicators,
    modifier: Modifier = Modifier,
    iconSize: Dp = 14.dp
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        when (indicators.fillerKind) {
            "filler" -> FillerChip(partial = false)
            "mixed" -> FillerChip(partial = true)
        }
        if (indicators.subtitle) {
            Icon(
                imageVector = Icons.Default.ClosedCaption,
                contentDescription = "ترجمة",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(iconSize)
            )
        }
        if (indicators.downloaded) {
            Icon(
                imageVector = Icons.Default.DownloadDone,
                contentDescription = "محمّل محليًا",
                tint = Color(0xFF2E7D32),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun FillerChip(partial: Boolean, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (partial) Color(0xFFE23B2E).copy(alpha = 0.55f) else Color(0xFFE23B2E))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = if (partial) "حشو جزئي" else "حشو",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
