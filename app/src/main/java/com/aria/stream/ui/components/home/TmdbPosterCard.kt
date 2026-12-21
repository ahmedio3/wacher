package com.aria.stream.ui.components.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.aria.stream.ui.components.PosterCard

/** Home rail card: a thin variant of the unified [PosterCard]. */
@Composable
fun TmdbPosterCard(
    title: String,
    posterUrl: String,
    rating: Double,
    year: String,
    isTv: Boolean,
    isInMyList: Boolean,
    onClick: () -> Unit,
    onToggleMyList: () -> Unit,
    onShare: () -> Unit
) {
    PosterCard(
        title = title,
        posterRaw = posterUrl,
        rating = rating,
        subtitle = year,
        cardWidth = 120.dp,
        posterHeight = 175.dp,
        isInMyList = isInMyList,
        onClick = onClick,
        onToggleMyList = onToggleMyList,
        onShare = onShare
    )
}
