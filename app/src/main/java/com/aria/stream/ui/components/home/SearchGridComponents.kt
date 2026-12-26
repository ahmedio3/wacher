package com.aria.stream.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.ui.components.SearchResultCard
import com.aria.stream.ui.components.PosterLabelBadge
import com.aria.stream.ui.components.shimmerBrush

/** Search grid card: a thin variant of the unified [PosterCard]. */
@Composable
fun SearchGridCard(
    item: TmdbMediaItem,
    onClick: () -> Unit,
    isInMyList: Boolean = false,
    onToggleMyList: () -> Unit = {},
    onShare: () -> Unit = {},
    wide: Boolean = false
) {
    SearchResultCard(
        wide = wide,
        title = item.title ?: item.name ?: "",
        posterRaw = item.posterPath ?: "",
        // TMDB's backdrop is a real 16:9 image, shown as one in wide mode.
        landscapeRaw = item.backdropPath?.let {
            "https://image.tmdb.org/t/p/w780$it"
        } ?: "",
        rating = item.voteAverage ?: 0.0,
        subtitle = item.releaseDate?.take(4) ?: item.firstAirDate?.take(4) ?: "",
        meta = listOf(
            listOfNotNull(
                if (item.mediaType == "tv") "مسلسل" else "فيلم",
                item.releaseDate ?: item.firstAirDate
            ).joinToString(" • ")
        ),
        description = item.overview.orEmpty(),
        isInMyList = isInMyList,
        onClick = onClick,
        onToggleMyList = onToggleMyList,
        onShare = onShare,
        badges = { PosterLabelBadge(if (item.mediaType == "tv") "مسلسل" else "فيلم") }
    )
}

@Composable
fun SearchGridSkeleton() {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = false
    ) {
        items(9) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.7f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(shimmerBrush())
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .height(14.dp)
                        .fillMaxWidth(0.8f)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerBrush())
                )
            }
        }
    }
}
