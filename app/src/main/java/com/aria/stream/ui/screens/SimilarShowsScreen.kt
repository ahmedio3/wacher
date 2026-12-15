package com.aria.stream.ui.screens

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
import androidx.compose.runtime.collectAsState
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
import coil.compose.AsyncImage
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.ui.components.IosIcons
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.rememberDelayedSkeleton
import com.aria.stream.ui.theme.AppIcons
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
    val movieRecommendations by viewModel.movieRecommendations.collectAsState()
    val tvRecommendations by viewModel.tvRecommendations.collectAsState()
    val movieDetails by viewModel.movieDetails.collectAsState()
    val tvDetails by viewModel.tvDetails.collectAsState()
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
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = IosIcons.ChevronRight,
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
                Text(
                    text = "مفيش عروض مشابهة متاحة للعمل ده حالياً.",
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                )
            }
        }

        val list = (state as? RequestState.Success)?.data ?: emptyList()
        val allShows = remember(list, extraPages) {
            (list + extraPages).distinctBy { "${it.id}-${it.mediaType ?: mediaType}" }
        }
        AnimatedVisibility(visible = state is RequestState.Success, enter = fadeIn(), exit = fadeOut()) {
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
                        onClick = { onOpenShow(show.id, show.mediaType ?: mediaType) }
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
                                    scope.launch {
                                        val page = viewModel.fetchRecommendationsPage(
                                            mediaId = mediaId,
                                            mediaType = mediaType,
                                            page = nextPage
                                        )
                                        if (page.isEmpty()) {
                                            moreExhausted = true
                                        } else {
                                            extraPages = extraPages + page
                                            nextPage += 1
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
                                    text = "عرض المزيد",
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
}

@Composable
private fun SimilarShowCard(
    show: TmdbMediaItem,
    mediaType: String,
    onClick: () -> Unit
) {
    val posterUrl = "https://image.tmdb.org/t/p/w185${show.posterPath}"
    val title = show.title ?: show.name ?: "غير معروف"
    val vote = show.voteAverage
    val year = (show.releaseDate ?: show.firstAirDate)
        ?.take(4)
        ?.takeIf { it.length == 4 && it.all { c -> c.isDigit() } }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.71f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = posterUrl,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Right,
            modifier = Modifier.fillMaxWidth()
        )
        // Year and rating under the title: the small badge on the poster was too
        // small to read, and the year was missing entirely.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (year != null) {
                Text(
                    text = year,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                )
            }
            if (vote != null && vote > 0) {
                Icon(
                    imageVector = AppIcons.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(10.dp)
                )
                Text(
                    text = String.format("%.1f", vote),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)
                )
            }
        }
    }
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
