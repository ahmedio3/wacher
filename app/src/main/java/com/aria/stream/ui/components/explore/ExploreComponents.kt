package com.aria.stream.ui.components.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aria.stream.data.remote.moviebox.models.SearchResult
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.PosterLabelBadge

@Composable
fun ExplorePosterCard(
    item: SearchResult,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isInMyList: Boolean = false,
    onToggleMyList: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null
) {
    // Unified poster card; explore keeps its gradient + type pill as badges.
    PosterCard(
        title = item.title,
        posterRaw = item.posterUrl,
        rating = item.rating,
        subtitle = listOf(item.year, item.country).filter { it.isNotBlank() }.joinToString(" • "),
        aspectRatio = 2f / 3f,
        cornerRadius = 14.dp,
        titleMaxLines = 2,
        modifier = modifier,
        isInMyList = isInMyList,
        onClick = onClick,
        onToggleMyList = onToggleMyList,
        onShare = onShare,
        badges = {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(46.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                        )
                    )
            )
            PosterLabelBadge(
                if (item.type == "series") "مسلسل" else "فيلم",
                alignment = Alignment.BottomStart
            )
        }
    )
}
