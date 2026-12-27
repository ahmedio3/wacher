package com.aria.stream.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.aria.stream.utils.WorkKeys
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaTextButton

data class PendingShare(val title: String, val id: String, val mediaType: String)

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
    /** Opens any work's detail page from its parent id, whatever its origin. */
    onOpenWork: (parentId: String, mediaType: String, title: String, poster: String) -> Unit =
        { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    // Saveable so the scroll position survives leaving Home and
    // coming back, like the other tabs.
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val watchlistSettled by viewModel.watchlistSettled.collectAsStateWithLifecycle()
    val trendingMoviesState by viewModel.trendingMovies.collectAsStateWithLifecycle()
    val trendingTvState by viewModel.trendingTv.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val showContinueWatching by viewModel.showContinueWatching.collectAsStateWithLifecycle()
    val showMyList by viewModel.showMyList.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val watchlistIds = remember(watchlistItems) {
        watchlistItems.mapTo(HashSet()) { WorkKeys.keyFor(it.id, it.mediaType) }
    }

    // Offline with nothing stored: the carousels below draw nothing, so say why.
    val noLocalContent = (!showContinueWatching || continueWatching.isEmpty()) &&
        (!showMyList || watchlistItems.isEmpty())
    val trendingFailed = trendingMoviesState is RequestState.Error &&
        trendingTvState is RequestState.Error
    // Loaded fine but nothing came back and nothing is saved locally: say so
    // plainly instead of leaving a blank page under the header.
    val homeEmpty = watchlistSettled && noLocalContent &&
        (trendingMoviesState as? RequestState.Success)?.data?.isEmpty() == true &&
        (trendingTvState as? RequestState.Success)?.data?.isEmpty() == true
    // The phone itself says there is no network: that is worth saying at once,
    // instead of a shimmer until a socket dies half a minute later.
    val online by com.aria.stream.utils.NetworkMonitor.online.collectAsStateWithLifecycle()
    // The big block only when there is nothing stored to show; with local
    // content the page stays and a small strip carries the fact instead.
    // Until Room's first watchlist emission lands the list only
    // looks empty; gating on it stops the empty/offline block (and
    // the banner swap) flashing at every cold start.
    val showOfflineState = watchlistSettled && noLocalContent &&
        (!online || trendingFailed)
    val showOfflineBanner = watchlistSettled && !noLocalContent &&
        (!online || trendingFailed)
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

    // Lazy, one item per section: entering Home composes only the
    // sections near the viewport. The old scrolling Column composed
    // every rail, card and image at once during the navigation
    // transition, which was the visible pause on entry; Downloads,
    // already lazy, never showed it.
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
      item(key = "home-header", contentType = "home-header") {
        HomeHeader(
            photoUrl = user?.photoUrl?.toString(),
            onAvatarClick = onNavigateToProfile
        )

        Spacer(modifier = Modifier.height(4.dp))
      }
      item(key = "home-state", contentType = "home-state") {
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
                com.aria.stream.ui.components.AriaOutlinedButton(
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

      }
      item(key = "home-featured", contentType = "home-featured") {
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

        // No orphan gap when the featured carousel drew nothing.
        if (trendingMoviesState is RequestState.Loading ||
            (trendingMoviesState as? RequestState.Success)
                ?.data?.isNotEmpty() == true
        ) {
            Spacer(modifier = Modifier.height(28.dp))
        }
      }
      if (showContinueWatching && continueWatching.isNotEmpty()) {
        item(key = "home-continue-watching", contentType = "home-continue-watching") {
            ContinueWatchingSection(
                items = continueWatching.take(12),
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
                    onOpenWork(item.parentId, item.mediaType, item.title, item.posterPath)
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
      }
      if (showMyList && watchlistItems.isNotEmpty()) {
        item(key = "home-watchlist", contentType = "home-watchlist") {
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
                AriaTextButton(onClick = onNavigateToWatchlist) {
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
                            onOpenWork(item.id, item.mediaType, item.title, item.posterPath)
                        },
                        isInMyList = true,
                        onToggleMyList = { viewModel.toggleWatchlist(item.id, item.title, item.posterPath, item.mediaType, item.rating) },
                        onShare = {
                            // Extension works share their aria://ext link;
                            // MAL/MovieBox/TMDB go through the share sheet
                            // with a bare id.
                            when {
                                item.id.startsWith("ext_mal") -> {
                                    pendingShare = PendingShare(
                                        item.title,
                                        item.id.removePrefix("ext_mal"),
                                        "mal"
                                    )
                                    showShareSheet = true
                                }
                                item.id.startsWith("ext_") ->
                                    com.aria.stream.ui.components
                                        .shareExtensionWork(
                                            context, item.title, item.id
                                        )
                                else -> {
                                    pendingShare = PendingShare(
                                        item.title,
                                        WorkKeys.rawId(item.id).removePrefix("mb_"),
                                        item.mediaType
                                    )
                                    showShareSheet = true
                                }
                            }
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(28.dp))
        }
      }
      item(key = "home-trending-movies", contentType = "home-trending-movies") {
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
            isInMyList = { WorkKeys.keyFor(it.id.toString(), "movie") in watchlistIds },
            onToggleMyList = { item ->
                viewModel.toggleWatchlist(item.id.toString(), item.title ?: item.name ?: "", item.posterPath ?: "", item.mediaType ?: "movie", item.voteAverage ?: 0.0)
            },
            onShare = { item ->
                pendingShare = PendingShare(item.title ?: item.name ?: "", item.id.toString(), item.mediaType ?: "movie")
                showShareSheet = true
            },
            onRetry = if (showOfflineState || showOfflineBanner) null else retryHome
        )

        Spacer(modifier = Modifier.height(28.dp))
      }
      item(key = "home-trending-tv", contentType = "home-trending-tv") {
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
            isInMyList = { WorkKeys.keyFor(it.id.toString(), "tv") in watchlistIds },
            onToggleMyList = { item ->
                viewModel.toggleWatchlist(item.id.toString(), item.title ?: item.name ?: "", item.posterPath ?: "", item.mediaType ?: "tv", item.voteAverage ?: 0.0)
            },
            onShare = { item ->
                pendingShare = PendingShare(item.title ?: item.name ?: "", item.id.toString(), item.mediaType ?: "tv")
                showShareSheet = true
            },
            onRetry = if (showOfflineState || showOfflineBanner) null else retryHome
        )

      }
      item(key = "home-mal", contentType = "home-mal") {
        // The MAL ranking, below the TMDB sections. Home is TMDB
        // and MAL only; extension rails have their own section.
        MalHomeRail(
            viewModel = viewModel,
            watchlistItems = watchlistItems,
            onOpenWork = onOpenWork,
            onShareMal = { title, malId ->
                pendingShare = PendingShare(title, malId.toString(), "mal")
                showShareSheet = true
            }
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
