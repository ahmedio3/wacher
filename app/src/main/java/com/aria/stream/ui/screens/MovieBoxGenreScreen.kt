package com.aria.stream.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.remote.moviebox.models.SearchResult
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.EmptyState
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.explore.ExplorePosterCard
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls
import com.aria.stream.ui.components.rememberDelayedSkeleton
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.itemsByKey
import com.aria.stream.utils.userMessageFor

/**
 * The notable titles of one MovieBox tag (Thriller, Drama, ...), opened by
 * tapping a genre chip on the MovieBox detail page. MovieBox has no true
 * genre catalogue endpoint, so the API seeds several searches per genre and
 * keeps exact genre matches, playable and best rated first.
 */
@Composable
fun MovieBoxGenreScreen(
    genre: String,
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onOpenShow: (String, String, String, String) -> Unit
) {
    var items by remember(genre) { mutableStateOf<List<SearchResult>>(emptyList()) }
    var isLoading by remember(genre) { mutableStateOf(true) }
    var errorMessage by remember(genre) { mutableStateOf<String?>(null) }
    var retryTrigger by remember(genre) { mutableIntStateOf(0) }
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val showSkeleton = rememberDelayedSkeleton(isLoading)

    LaunchedEffect(genre, retryTrigger) {
        isLoading = true
        errorMessage = null
        try {
            val result = kotlinx.coroutines.withTimeout(30_000L) {
                viewModel.movieBoxRepository.browse(
                    genre = genre.lowercase(),
                    type = "all",
                    sort = "rating",
                    safeMode = true,
                    limit = 30
                )
            }
            result.onSuccess { found ->
                items = found
                    .filter { it.subjectId.isNotBlank() }
                    .distinctBy { it.subjectId }
            }.onFailure { failure ->
                errorMessage = userMessageFor(failure)
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            errorMessage = "انتهت مهلة الاتصال."
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            errorMessage = userMessageFor(e)
        } finally {
            isLoading = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(top = FloatingControlsHeight)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            when {
                isLoading -> {
                    if (showSkeleton) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            userScrollEnabled = false
                        ) {
                            items(9) {
                                SkeletonItem(
                                    width = 112.dp,
                                    height = 168.dp,
                                    cornerRadius = 14.dp,
                                    modifier = Modifier.aspectRatio(2f / 3f)
                                )
                            }
                        }
                    }
                }
                errorMessage != null && items.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = errorMessage ?: "تعذر تحميل عروض هذا التصنيف",
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            AriaOutlinedButton(
                                onClick = {
                                    com.aria.stream.utils.NetworkMonitor.requestRetry()
                                    retryTrigger++
                                },
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(text = "إعادة المحاولة")
                            }
                        }
                    }
                }
                items.isEmpty() -> {
                    EmptyState(
                        message = "لا توجد عروض متاحة في هذا التصنيف حاليًا.",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .padding(horizontal = 32.dp),
                        messageStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 13.sp)
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsByKey(items, id = { it.subjectId }) { item ->
                            val targetType = if (item.type == "series") "tv" else "movie"
                            ExplorePosterCard(
                                item = item,
                                onClick = {
                                    viewModel.recordRecentView(
                                        RecentViewedItem(
                                            id = item.subjectId,
                                            title = item.title,
                                            posterPath = item.posterUrl,
                                            mediaType = targetType,
                                            year = item.year,
                                            rating = item.rating,
                                            isMovieBox = true
                                        )
                                    )
                                    onOpenShow(item.subjectId, targetType, item.title, item.posterUrl)
                                },
                                isInMyList = watchlistItems.any { it.id == "mb_${item.subjectId}" },
                                onToggleMyList = {
                                    viewModel.toggleWatchlist(
                                        "mb_${item.subjectId}",
                                        item.title,
                                        item.posterUrl,
                                        targetType,
                                        item.rating
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        FloatingScreenControls(
            title = genre,
            onBack = onBackClick,
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}
