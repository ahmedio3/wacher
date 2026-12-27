package com.aria.stream.ui.components.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaTextButton

@Composable
fun MediaCategoryCarousel(
    title: String,
    state: RequestState<List<TmdbMediaItem>>,
    onItemClick: (TmdbMediaItem) -> Unit,
    isInMyList: (TmdbMediaItem) -> Boolean = { false },
    onToggleMyList: (TmdbMediaItem) -> Unit = {},
    onShare: (TmdbMediaItem) -> Unit = {},
    onRetry: (() -> Unit)? = null
) {
    // Saveable row position: leaving Home (or scrolling the rail
    // off-screen) must not reset the rail to its first card.
    val rowState = rememberSaveable(title, saver = LazyListState.Saver) { LazyListState() }

    // An empty result draws nothing, so no section title hangs over empty
    // space. A failure is different: one small line with a retry, so the
    // rail does not silently disappear. Callers that already show a bigger
    // offline block pass no retry and the rail stays hidden.
    if (state is RequestState.Error && onRetry == null) return
    if (state is RequestState.Success && state.data.isEmpty()) return

    Column {
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )

        when (state) {
            is RequestState.Success -> {
                val items = state.data
                if (items.isNotEmpty()) {
                    LazyRow(
                        state = rowState,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsByKey(items, id = { it.id }) { item ->
                            val posterUrl = if (!item.posterPath.isNullOrEmpty()) {
                                "https://image.tmdb.org/t/p/w342${item.posterPath}"
                            } else ""

                            TmdbPosterCard(
                                title = item.title ?: item.name ?: "",
                                posterUrl = posterUrl,
                                rating = item.voteAverage ?: 0.0,
                                year = item.releaseDate?.take(4) ?: item.firstAirDate?.take(4) ?: "",
                                isTv = item.mediaType == "tv",
                                isInMyList = isInMyList(item),
                                onClick = { onItemClick(item) },
                                onToggleMyList = { onToggleMyList(item) },
                                onShare = { onShare(item) }
                            )
                        }
                    }
                }
            }
            is RequestState.Loading -> {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(5) {
                        // Same bounds as the real card (175 poster + 6 +
                        // 16 title line + 14 year line) so the rail does
                        // not jump taller when the data lands.
                        Column {
                            SkeletonItem(width = 120.dp, height = 175.dp, cornerRadius = 16.dp)
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(modifier = Modifier.height(16.dp)) {
                                SkeletonItem(width = 96.dp, height = 12.dp, cornerRadius = 6.dp)
                            }
                            Box(modifier = Modifier.height(14.dp)) {
                                SkeletonItem(width = 48.dp, height = 10.dp, cornerRadius = 5.dp)
                            }
                        }
                    }
                }
            }
            is RequestState.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "تعذر تحميل هذا القسم",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                    if (onRetry != null) {
                        AriaTextButton(onClick = onRetry) {
                            Text(
                                text = "إعادة المحاولة",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
            else -> {}
        }
    }
}
