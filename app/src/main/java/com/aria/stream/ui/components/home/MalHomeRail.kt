package com.aria.stream.ui.components.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.screens.malParentId
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.itemsByKey

/**
 * The MAL ranking rail on the home page. Home is TMDB and MAL only;
 * extension main-page rails live in their own extensions section.
 */
@Composable
fun MalHomeRail(
    viewModel: MovieViewModel,
    watchlistItems: List<WatchlistEntity>,
    onOpenWork: (
        parentId: String,
        mediaType: String,
        title: String,
        poster: String,
    ) -> Unit,
    onShareMal: (title: String, malId: Int) -> Unit,
) {
    val context = LocalContext.current
    val rowState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    // Start from the cached ranking so returning to Home shows the
    // rail at once instead of a skeleton and a fresh fetch.
    var malItems by remember {
        mutableStateOf(MalClient.cachedRanking().orEmpty())
    }
    var settled by remember { mutableStateOf(MalClient.cachedRanking() != null) }
    var failed by remember { mutableStateOf(false) }
    var retryTick by remember { mutableStateOf(0) }
    val online by com.aria.stream.utils.NetworkMonitor.online
        .collectAsStateWithLifecycle()
    // Retries on the button and when the network comes back; a failure
    // used to delete the rail silently for the whole Home visit.
    LaunchedEffect(online, retryTick) {
        if (online && !MalClient.rankingFresh()) {
            val result = MalClient.ranking()
            val fresh = result.getOrNull()
            if (!fresh.isNullOrEmpty()) {
                malItems = fresh
                failed = false
            } else if (malItems.isEmpty()) {
                failed = true
            }
            settled = true
        } else if (!online && malItems.isEmpty()) {
            settled = true
            failed = true
        }
    }
    if (settled && malItems.isEmpty() && !failed) return

    Column {
        Text(
            text = "أنمي رائج على MAL",
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium
                .copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
        if (failed && malItems.isEmpty()) {
            Text(
                text = "تعذر تحميل أنمي MAL",
                modifier = Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
            )
            com.aria.stream.ui.components.AriaTextButton(
                onClick = { failed = false; settled = false; retryTick++ },
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text(text = "إعادة المحاولة") }
            Spacer(modifier = Modifier.height(28.dp))
            return@Column
        }
        if (!settled) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false,
            ) {
                items(4) {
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
            Spacer(modifier = Modifier.height(28.dp))
            return@Column
        }
        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsByKey(malItems, id = { it.malId }) { item ->
                val parentId = malParentId(item.malId)
                val mediaType = if (item.isMovie) "movie" else "tv"
                PosterCard(
                    title = item.title,
                    posterRaw = item.posterUrl.orEmpty(),
                    rating = item.score ?: 0.0,
                    subtitle = item.year?.toString().orEmpty(),
                    cardWidth = 120.dp,
                    posterHeight = 175.dp,
                    isInMyList = watchlistItems.any { it.id == parentId },
                    onToggleMyList = {
                        com.aria.stream.data.local.WorkRefStore.putAsync(
                            context,
                            com.aria.stream.data.local.WorkRefEntity(
                                parentId = parentId,
                                kind = "mal",
                                malId = item.malId,
                                title = item.title,
                                posterUrl = item.posterUrl.orEmpty(),
                                mediaType = mediaType,
                            )
                        )
                        viewModel.toggleWatchlist(
                            parentId, item.title,
                            item.posterUrl.orEmpty(),
                            mediaType, item.score ?: 0.0
                        )
                    },
                    onShare = { onShareMal(item.title, item.malId) },
                    onClick = {
                        viewModel.recordRecentView(
                            RecentViewedItem(
                                id = parentId,
                                title = item.title,
                                posterPath = item.posterUrl.orEmpty(),
                                mediaType = mediaType,
                                year = item.year?.toString().orEmpty(),
                                rating = item.score ?: 0.0,
                                isMovieBox = false
                            )
                        )
                        onOpenWork(
                            parentId, mediaType, item.title,
                            item.posterUrl.orEmpty()
                        )
                    }
                )
            }
        }
        Spacer(modifier = Modifier.height(28.dp))
    }
}
