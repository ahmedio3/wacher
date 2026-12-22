package com.aria.stream.ui.screens

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.pressable

import com.aria.stream.ui.components.floatingMaterial

import com.aria.stream.ui.components.PressTier

import com.aria.stream.ui.components.EmptyState

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.shareShowUrl

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.rememberDelayedSkeleton
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.utils.itemsByKey
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

/**
 * "عروض مشابهة": the recommendations TMDB sends with the details call, laid out
 * as a poster grid. Opened from the chip on the story heading row.
 */
@Composable
fun SimilarShowsScreen(
    mediaId: Int,
    mediaType: String,
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onOpenShow: (Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isTv = mediaType != "movie"
    val movieRecommendations by viewModel.movieRecommendations.collectAsStateWithLifecycle()
    val tvRecommendations by viewModel.tvRecommendations.collectAsStateWithLifecycle()
    val movieDetails by viewModel.movieDetails.collectAsStateWithLifecycle()
    val tvDetails by viewModel.tvDetails.collectAsStateWithLifecycle()
    // TMDB answers in Arabic here, so the English name comes from the details'
    // original title, which the same response already carries.
    val englishTitle = if (isTv) {
        (tvDetails[mediaId] as? RequestState.Success)?.data?.originalName
    } else {
        (movieDetails[mediaId] as? RequestState.Success)?.data?.originalTitle
    }
    val state: RequestState<List<TmdbMediaItem>> =
        if (isTv) (tvRecommendations[mediaId] ?: RequestState.Loading)
        else (movieRecommendations[mediaId] ?: RequestState.Loading)

    LaunchedEffect(mediaId, mediaType) {
        viewModel.ensureRecommendations(mediaId, mediaType)
    }

    // Hold the shimmer back briefly so a cached list never flashes a skeleton.
    val showSkeleton = rememberDelayedSkeleton(state is RequestState.Loading)

    // "عرض المزيد": the first page arrives with the details call, every page after
    // that is one more request. Pages are kept per screen and dropped on leaving.
    val scope = rememberCoroutineScope()
    var extraPages by remember(mediaId, mediaType) { mutableStateOf<List<TmdbMediaItem>>(emptyList()) }
    var nextPage by remember(mediaId, mediaType) { mutableIntStateOf(2) }
    var loadingMore by remember(mediaId, mediaType) { mutableStateOf(false) }
    var moreExhausted by remember(mediaId, mediaType) { mutableStateOf(false) }
    var loadMoreFailed by remember(mediaId, mediaType) { mutableStateOf(false) }
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .height(44.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(40.dp)
                    .floatingMaterial(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                    .touchTargetAtLeast(44.dp)
                    .pressable(tier = PressTier.Small, onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AriaIcons.ChevronRight,
                    contentDescription = "رجوع",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "عروض مشابهة",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!englishTitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = englishTitle,
                        fontSize = 13.sp,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        AnimatedVisibility(visible = state is RequestState.Loading, enter = fadeIn(), exit = fadeOut()) {
            SimilarShowsSkeleton(showShimmer = showSkeleton)
        }

        AnimatedVisibility(
            visible = state is RequestState.Error,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = (state as? RequestState.Error)?.message
                            ?: "تعذر تحميل العروض المشابهة، تحقق من اتصالك",
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = {
                            com.aria.stream.utils.NetworkMonitor.requestRetry()
                            viewModel.ensureRecommendations(mediaId, mediaType)
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(text = "إعادة المحاولة")
                    }
                }
            }
        }

        val list = (state as? RequestState.Success)?.data ?: emptyList()
        val allShows = remember(list, extraPages) {
            (list + extraPages).distinctBy { "${it.id}-${it.mediaType ?: mediaType}" }
        }
        AnimatedVisibility(
            visible = state is RequestState.Success && allShows.isEmpty(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            EmptyState(
                message = "لا توجد عروض مشابهة متاحة لهذا العمل حالياً.",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(horizontal = 32.dp),
                messageStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 13.sp)
            )
        }

        AnimatedVisibility(
            visible = state is RequestState.Success && allShows.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                itemsByKey(allShows, id = { "${it.id}-${it.mediaType ?: mediaType}" }) { show ->
                    SimilarShowCard(
                        show = show,
                        mediaType = mediaType,
                        isInMyList = watchlistItems.any { it.id == show.id.toString() },
                        onClick = { onOpenShow(show.id, show.mediaType ?: mediaType) },
                        onToggleMyList = {
                            viewModel.toggleWatchlist(
                                show.id.toString(),
                                show.title ?: show.name ?: "",
                                show.posterPath ?: "",
                                show.mediaType ?: mediaType,
                                show.voteAverage ?: 0.0
                            )
                        },
                        onShare = {
                            pendingShare = PendingShare(
                                show.title ?: show.name ?: "",
                                show.id.toString(),
                                show.mediaType ?: mediaType
                            )
                        }
                    )
                }
                if (!moreExhausted) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(
                                enabled = !loadingMore,
                                onClick = {
                                    if (loadingMore) return@TextButton
                                    loadingMore = true
                                    loadMoreFailed = false
                                    com.aria.stream.utils.NetworkMonitor.requestRetry()
                                    scope.launch {
                                        val page = viewModel.fetchRecommendationsPage(
                                            mediaId = mediaId,
                                            mediaType = mediaType,
                                            page = nextPage
                                        )
                                        when {
                                            page == null -> loadMoreFailed = true
                                            page.isEmpty() -> moreExhausted = true
                                            else -> {
                                                extraPages = extraPages + page
                                                nextPage += 1
                                            }
                                        }
                                        loadingMore = false
                                    }
                                }
                            ) {
                                if (loadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(
                                    text = if (loadMoreFailed) "تعذر التحميل، إعادة المحاولة" else "عرض المزيد",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingShare?.let { shareItem ->
        ShowShareSheet(
            visible = true,
            title = shareItem.title,
            id = shareItem.id,
            mediaType = shareItem.mediaType,
            onDismiss = { pendingShare = null },
            onNativeShare = { url ->
                shareShowUrl(context, shareItem.title, url)
                pendingShare = null
            }
        )
    }
}
@Composable
private fun SimilarShowCard(
    show: TmdbMediaItem,
    mediaType: String,
    isInMyList: Boolean,
    onClick: () -> Unit,
    onToggleMyList: () -> Unit,
    onShare: () -> Unit
) {
    PosterCard(
        title = show.title ?: show.name ?: "غير معروف",
        posterRaw = show.posterPath ?: "",
        rating = show.voteAverage ?: 0.0,
        subtitle = (show.releaseDate ?: show.firstAirDate)
            ?.take(4)
            ?.takeIf { it.length == 4 && it.all { c -> c.isDigit() } } ?: "",
        cornerRadius = 14.dp,
        titleMaxLines = 2,
        isInMyList = isInMyList,
        onClick = onClick,
        onToggleMyList = onToggleMyList,
        onShare = onShare
    )
}


/** Nine placeholder cards: the same grid, so nothing jumps when the list lands. */
@Composable
private fun SimilarShowsSkeleton(showShimmer: Boolean) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        repeat(3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                repeat(3) {
                    Column(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.71f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        SkeletonItem(
                            width = 70.dp,
                            height = 9.dp,
                            cornerRadius = 4.dp,
                            showShimmer = showShimmer
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                }
            }
        }
    }
}
