package com.aria.stream.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.ui.components.SkeletonBlock
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.rememberDelayedSkeleton
import com.aria.stream.ui.components.WatchlistPosterCard
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.shareShow
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.components.home.*
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import com.google.firebase.auth.FirebaseAuth
import com.aria.stream.utils.itemsByKey

data class PendingShare(val title: String, val id: String, val mediaType: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: MovieViewModel,
    onNavigateToDetails: (Int, String) -> Unit,
    onNavigateToMovieBoxDetails: (String, String, String, String) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToWatchlist: () -> Unit = {},
    onNavigateToProfile: () -> Unit = {},
    onResumePlayback: (String, String, String) -> Unit = { _, _, _ -> },
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> },
    onSeeAllContinueWatching: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val trendingMoviesState by viewModel.trendingMovies.collectAsStateWithLifecycle()
    val trendingTvState by viewModel.trendingTv.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val showContinueWatching by viewModel.showContinueWatching.collectAsStateWithLifecycle()
    val showMyList by viewModel.showMyList.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Offline with nothing stored: the carousels below draw nothing, so say why.
    val noLocalContent = (!showContinueWatching || continueWatching.isEmpty()) &&
        (!showMyList || watchlistItems.isEmpty())
    val trendingFailed = trendingMoviesState is RequestState.Error &&
        trendingTvState is RequestState.Error
    // Loaded fine but nothing came back and nothing is saved locally: say so
    // plainly instead of leaving a blank page under the header.
    val homeEmpty = noLocalContent &&
        (trendingMoviesState as? RequestState.Success)?.data?.isEmpty() == true &&
        (trendingTvState as? RequestState.Success)?.data?.isEmpty() == true
    // The phone itself says there is no network: that is worth saying at once,
    // instead of a shimmer until a socket dies half a minute later.
    val online by com.aria.stream.utils.NetworkMonitor.online.collectAsStateWithLifecycle()
    // The big block only when there is nothing stored to show; with local
    // content the page stays and a small strip carries the fact instead.
    val showOfflineState = noLocalContent && (!online || trendingFailed)
    val showOfflineBanner = !noLocalContent && (!online || trendingFailed)
    val retryHome = {
        // A tap on retry is a real attempt, whatever the monitor believes.
        com.aria.stream.utils.NetworkMonitor.requestRetry()
        viewModel.fetchHomeContent()
    }

    // Back on the network with nothing loaded: one quiet retry, so the screen
    // does not sit on a shimmer until he taps. The view model ignores it while
    // a fetch is already running.
    LaunchedEffect(online) {
        if (online && (trendingMoviesState is RequestState.Error ||
                trendingTvState is RequestState.Error)
        ) {
            viewModel.fetchHomeContent()
        }
    }

    var user by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser) }

    DisposableEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { authState ->
            user = authState.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    var showShareSheet by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }

    // Pull-to-refresh (1.4.2): the spinner stays until both rails settle,
    // with a ceiling so a dead network never leaves it turning.
    var refreshing by remember { mutableStateOf(false) }
    val latestMoviesState by rememberUpdatedState(trendingMoviesState)
    val latestTvState by rememberUpdatedState(trendingTvState)
    LaunchedEffect(refreshing) {
        if (refreshing) {
            // The fetch keeps loaded rails as Success while it runs, so
            // the spinner runs a minimum beat, then waits for any rail
            // still loading, with a ceiling for a dead network.
            kotlinx.coroutines.delay(1_200)
            var waited = 0
            while ((latestMoviesState is RequestState.Loading ||
                    latestTvState is RequestState.Loading) && waited < 10_000
            ) {
                kotlinx.coroutines.delay(200)
                waited += 200
            }
            refreshing = false
        }
    }
    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()

    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            retryHome()
        },
        state = pullState,
        indicator = {
            androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = MaterialTheme.colorScheme.surface,
                color = MaterialTheme.colorScheme.primary
            )
        },
        modifier = Modifier.fillMaxSize()
    ) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(scrollState)
    ) {
        // 1. Sleek Top Header
        HomeHeader(
            photoUrl = user?.photoUrl?.toString(),
            onAvatarClick = onNavigateToProfile
        )

        Spacer(modifier = Modifier.height(4.dp))

        if (homeEmpty) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "لا يوجد محتوى لعرضه الآن",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "لم تصلنا أعمال رائجة، وليس لديك شيء في قائمتك أو متابعة المشاهدة بعد. جرّب البحث عن فيلم أو مسلسل.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    textAlign = TextAlign.Center
                )
                androidx.compose.material3.OutlinedButton(
                    onClick = retryHome,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
                ) {
                    Text(text = "إعادة المحاولة")
                }
            }
        } else if (showOfflineState) {
            HomeOfflineState(onRetry = retryHome)
        } else if (showOfflineBanner) {
            HomeOfflineBanner(onRetry = retryHome)
        }

        // 2. Featured Carousel (Top 5 trending movies)
        when (val trendingState = trendingMoviesState) {
            is RequestState.Success -> {
                val featured = trendingState.data.take(5)
                if (featured.isNotEmpty()) {
                    FeaturedCarousel(
                        items = featured,
                        onItemClick = { item ->
                            viewModel.recordRecentView(
                                RecentViewedItem(
                                    id = item.id.toString(),
                                    title = item.title ?: item.name ?: "",
                                    posterPath = item.posterPath ?: "",
                                    mediaType = "movie",
                                    year = item.releaseDate?.take(4) ?: "",
                                    rating = item.voteAverage ?: 0.0,
                                    isMovieBox = false
                                )
                            )
                            onNavigateToDetails(item.id, "movie")
                        }
                    )
                }
            }
            is RequestState.Loading -> {
                // Same bounds as FeaturedCarousel: the "مميز اليوم" header, the
                // 200dp pager inset by 20dp, and the page-indicator row, so
                // nothing is clipped on a 360dp screen and nothing jumps when
                // the real carousel replaces it.
                val showShimmer = rememberDelayedSkeleton(true)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        SkeletonItem(
                            width = 96.dp,
                            height = 24.dp,
                            cornerRadius = 6.dp,
                            showShimmer = showShimmer
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        SkeletonBlock(
                            height = 200.dp,
                            cornerRadius = 24.dp,
                            showShimmer = showShimmer
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(5) { index ->
                            SkeletonItem(
                                width = if (index == 0) 26.dp else 6.dp,
                                height = 6.dp,
                                cornerRadius = 3.dp,
                                modifier = Modifier.padding(horizontal = 3.dp),
                                showShimmer = showShimmer
                            )
                        }
                    }
                }
            }
            else -> {}
        }

        Spacer(modifier = Modifier.height(28.dp))

        // 3. Continue Watching (متابعة المشاهدة) — direct resume, one card per show
        if (showContinueWatching && continueWatching.isNotEmpty()) {
            ContinueWatchingSection(
                items = continueWatching,
                onResume = { item ->
                    val playbackTitle = if (item.mediaType == "tv") {
                        "${item.title} - الموسم ${item.season} الحلقة ${item.episode}"
                    } else {
                        item.title
                    }
                    val localPath = item.localFilePath.takeIf {
                        it.isNotBlank() &&
                            (it.startsWith("content://") || java.io.File(it).exists())
                    }.orEmpty()
                    onResumePlayback(item.id, playbackTitle, localPath)
                },
                onOpenDetails = { item ->
                    if (item.isMovieBox) {
                        onNavigateToMovieBoxDetails(
                            item.parentId,
                            item.mediaType,
                            item.title,
                            item.posterPath
                        )
                    } else {
                        item.parentId.toIntOrNull()?.let { parentId ->
                            onNavigateToDetails(parentId, item.mediaType)
                        }
                    }
                },
                onViewPoster = { item ->
                    val raw = item.imagePath.ifBlank { item.posterPath }
                    val url = when {
                        raw.isBlank() -> ""
                        raw.startsWith("http") -> com.aria.stream.utils.fullQualityImageUrl(raw)
                        else -> "https://image.tmdb.org/t/p/original$raw"
                    }
                    if (url.isNotBlank()) {
                        onViewImage(
                            url,
                            item.title,
                            if (item.mediaType == "tv") "backdrop" else "poster"
                        )
                    }
                },
                onRemove = { item -> viewModel.removeFromContinueWatching(item.id) },
                onSeeAll = onSeeAllContinueWatching
            )
            Spacer(modifier = Modifier.height(28.dp))
        }

        // 4. Watchlist Section (قائمتي) — shown if not empty
        if (showMyList && watchlistItems.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "قائمتي",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                TextButton(onClick = onNavigateToWatchlist) {
                    Text("عرض الكل", style = MaterialTheme.typography.labelMedium)
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsByKey(watchlistItems, id = { it.id }) { item ->
                    WatchlistPosterCard(
                        modifier = Modifier.width(110.dp),
                        item = item,
                        onClick = {
                            viewModel.recordRecentView(
                                RecentViewedItem(
                                    id = item.id,
                                    title = item.title,
                                    posterPath = item.posterPath,
                                    mediaType = item.mediaType,
                                    rating = item.rating,
                                    isMovieBox = item.id.startsWith("mb_")
                                )
                            )
                            if (item.id.startsWith("mb_")) {
                                onNavigateToMovieBoxDetails(item.id.removePrefix("mb_"), item.mediaType, item.title, item.posterPath)
                            } else {
                                val type = if (item.mediaType == "tv") "tv" else "movie"
                                try { onNavigateToDetails(item.id.split("-")[0].toInt(), type) }
                                catch (caught: Exception) {
                                    if (caught is kotlinx.coroutines.CancellationException &&
                                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                                    onNavigateToDetails(item.id.hashCode(), type) }
                            }
                        },
                        isInMyList = true,
                        onToggleMyList = { viewModel.toggleWatchlist(item.id, item.title, item.posterPath, item.mediaType, item.rating) },
                        onShare = { pendingShare = PendingShare(item.title, item.id, item.mediaType); showShareSheet = true }
                    )
                }
            }
            Spacer(modifier = Modifier.height(28.dp))
        }

        // 5. Trending Movies (الأفلام الرائجة)
        MediaCategoryCarousel(
            title = "الأفلام الرائجة هذا الأسبوع",
            state = trendingMoviesState,
            onItemClick = { item ->
                viewModel.recordRecentView(
                    RecentViewedItem(
                        id = item.id.toString(),
                        title = item.title ?: item.name ?: "",
                        posterPath = item.posterPath ?: "",
                        mediaType = "movie",
                        year = item.releaseDate?.take(4) ?: "",
                        rating = item.voteAverage ?: 0.0,
                        isMovieBox = false
                    )
                )
                onNavigateToDetails(item.id, "movie")
            },
            isInMyList = { watchlistItems.any { w -> w.id == it.id.toString() } },
            onToggleMyList = { item ->
                viewModel.toggleWatchlist(item.id.toString(), item.title ?: item.name ?: "", item.posterPath ?: "", item.mediaType ?: "movie", item.voteAverage ?: 0.0)
            },
            onShare = { item ->
                pendingShare = PendingShare(item.title ?: item.name ?: "", item.id.toString(), item.mediaType ?: "movie")
                showShareSheet = true
            },
            onRetry = if (showOfflineState) null else retryHome
        )

        Spacer(modifier = Modifier.height(28.dp))

        // 6. Trending TV Shows (المسلسلات الرائجة)
        MediaCategoryCarousel(
            title = "المسلسلات الرائجة هذا الأسبوع",
            state = trendingTvState,
            onItemClick = { item ->
                viewModel.recordRecentView(
                    RecentViewedItem(
                        id = item.id.toString(),
                        title = item.title ?: item.name ?: "",
                        posterPath = item.posterPath ?: "",
                        mediaType = "tv",
                        year = item.firstAirDate?.take(4) ?: "",
                        rating = item.voteAverage ?: 0.0,
                        isMovieBox = false
                    )
                )
                onNavigateToDetails(item.id, "tv")
            },
            isInMyList = { watchlistItems.any { w -> w.id == it.id.toString() } },
            onToggleMyList = { item ->
                viewModel.toggleWatchlist(item.id.toString(), item.title ?: item.name ?: "", item.posterPath ?: "", item.mediaType ?: "movie", item.voteAverage ?: 0.0)
            },
            onShare = { item ->
                pendingShare = PendingShare(item.title ?: item.name ?: "", item.id.toString(), item.mediaType ?: "movie")
                showShareSheet = true
            },
            onRetry = if (showOfflineState) null else retryHome
        )

        Spacer(modifier = Modifier.height(100.dp))
    }
    }

    pendingShare?.let { shareItem: PendingShare ->
        ShowShareSheet(
            visible = showShareSheet,
            title = shareItem.title,
            id = shareItem.id,
            mediaType = shareItem.mediaType,
            onDismiss = { showShareSheet = false },
            onNativeShare = { url ->
                shareShowUrl(context, shareItem.title, url)
                showShareSheet = false
            }
        )
    }
}
