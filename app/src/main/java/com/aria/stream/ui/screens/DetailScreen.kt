package com.aria.stream.ui.screens

import com.aria.stream.ui.components.AriaSheet
import com.aria.stream.ui.components.detail.DetailBackButton

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.clickable

import androidx.activity.compose.BackHandler

import com.aria.stream.utils.userMessageFor
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.MenuDismissLayer
import com.aria.stream.ui.components.rememberPressState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.aria.stream.data.remote.*
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.shareShow
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.components.detail.*
import com.aria.stream.ui.components.moviebox.MovieBoxOverrideInfoSheet
import com.aria.stream.ui.components.moviebox.MovieBoxOverrideSheet
import com.aria.stream.ui.viewmodel.MovieBoxOverrideStore
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.ui.components.moviebox.MovieBoxDownloadSheet
import com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aria.stream.ui.viewmodel.ViewModelFactory
import com.aria.stream.ui.components.pressClickable
import androidx.compose.runtime.saveable.rememberSaveable

data class PendingWatchlist(
    val id: String,
    val title: String,
    val posterPath: String,
    val mediaType: String,
    val rating: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    mediaId: Int,
    mediaType: String,
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onNavigateToPlayer: (String, String, String) -> Unit,
    onNavigateToDetails: (Int, String) -> Unit = { _, _ -> },
    onOpenSimilar: (Int, String) -> Unit = { _, _ -> },
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    // Saveable, so coming back from the player lands where he left the page
    // (scroll, season and how much of a long season was drawn) instead of at
    // the top. The saved state lives on this page's back-stack entry, so a
    // fresh visit to the same show still opens at the top.
    val scrollState = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }

    // Loaded states
    val movieDetailsMap by viewModel.movieDetails.collectAsStateWithLifecycle()
    val tvDetailsMap by viewModel.tvDetails.collectAsStateWithLifecycle()
    val seasonDetailsMap by viewModel.seasonDetails.collectAsStateWithLifecycle()
    val downloadsList by viewModel.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val movieCertificationsMap by viewModel.movieCertifications.collectAsStateWithLifecycle()
    val tvContentRatingsMap by viewModel.tvContentRatings.collectAsStateWithLifecycle()
    val movieSimilarMap by viewModel.movieSimilar.collectAsStateWithLifecycle()
    val tvSimilarMap by viewModel.tvSimilar.collectAsStateWithLifecycle()

    // Subtitle sheet state
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var subtitleSheetTmdbId by remember { mutableStateOf("") }
    var subtitleSheetIsTv by remember { mutableStateOf(false) }
    var subtitleSheetSeason by remember { mutableIntStateOf(0) }
    var subtitleSheetEpisode by remember { mutableIntStateOf(0) }
    var subtitleSheetTitle by remember { mutableStateOf("") }
    var subtitleSheetPoster by remember { mutableStateOf("") }

    // Share sheet state
    var showShareSheet by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }

    // Selected season is hoisted so the floating subtitle action targets the same season
    val loadedTvDetails = (tvDetailsMap[mediaId] as? RequestState.Success)?.data
    var selectedTvSeason by rememberSaveable(mediaId, loadedTvDetails?.id) {
        mutableIntStateOf(
            loadedTvDetails?.seasons?.firstOrNull { it.seasonNumber > 0 }?.seasonNumber ?: 1
        )
    }

    // Quality chooser states
    var showMovieBoxSheet by remember { mutableStateOf(false) }
    var pendingDownloadId by remember { mutableStateOf("") }
    var pendingDownloadTitle by remember { mutableStateOf("") }
    var pendingDownloadPoster by remember { mutableStateOf("") }
    var pendingDownloadStillPath by remember { mutableStateOf("") }
    var pendingDownloadMediaType by remember { mutableStateOf("") }
    var pendingDownloadSeason by remember { mutableIntStateOf(0) }
    var pendingDownloadEpisode by remember { mutableIntStateOf(0) }
    var pendingDownloadYear by remember { mutableStateOf<Int?>(null) }

    val context = LocalContext.current.applicationContext as android.app.Application
    val shareContext = LocalContext.current
    val movieBoxViewModel: MovieBoxViewModel = viewModel(factory = ViewModelFactory(context))

    // Init fetch
    LaunchedEffect(mediaId) {
        if (mediaType == "movie") {
            viewModel.fetchMovieDetails(mediaId)
            viewModel.fetchMovieCertification(mediaId)
            viewModel.fetchMovieSimilar(mediaId)
        } else {
            viewModel.fetchTvDetails(mediaId)
            viewModel.fetchTvContentRating(mediaId)
            viewModel.fetchTvSimilar(mediaId)
        }
    }

    // Log OPENED activity once when the detail title becomes available
    val detailTitle = remember(mediaType, movieDetailsMap[mediaId], tvDetailsMap[mediaId]) {
        if (mediaType == "movie") {
            val state = movieDetailsMap[mediaId]
            if (state is RequestState.Success) state.data.title ?: "" else ""
        } else {
            val state = tvDetailsMap[mediaId]
            if (state is RequestState.Success) state.data.name ?: "" else ""
        }
    }
    LaunchedEffect(detailTitle) {
        if (detailTitle.isNotBlank()) {
            viewModel.logActivity("OPENED", detailTitle)
        }
    }

    // Single source of truth for the floating capsule actions
    val watchlistTarget: PendingWatchlist? = remember(
        mediaType,
        movieDetailsMap[mediaId],
        tvDetailsMap[mediaId]
    ) {
        if (mediaType == "movie") {
            val state = movieDetailsMap[mediaId]
            if (state is RequestState.Success) {
                val movie = state.data
                PendingWatchlist(
                    id = movie.id.toString(),
                    title = movie.title ?: "",
                    posterPath = movie.posterPath ?: "",
                    mediaType = "movie",
                    rating = movie.voteAverage ?: 0.0
                )
            } else null
        } else {
            val state = tvDetailsMap[mediaId]
            if (state is RequestState.Success) {
                val tv = state.data
                PendingWatchlist(
                    id = tv.id.toString(),
                    title = tv.name ?: "",
                    posterPath = tv.posterPath ?: "",
                    mediaType = "tv",
                    rating = tv.voteAverage ?: 0.0
                )
            } else null
        }
    }

    val shareTarget: PendingShare? = watchlistTarget?.let {
        PendingShare(title = it.title, id = it.id, mediaType = it.mediaType)
    }

    // Manual MovieBox match for this title (keyed by the TMDB id).
    val movieBoxOverrides by viewModel.movieBoxOverrides.collectAsStateWithLifecycle()
    // A saved match whose type disagrees with this page (movie match
    // under a series id or the reverse) is not this work's match: it
    // is neither shown nor used, matching the player's guard.
    val currentMovieBoxOverride = movieBoxOverrides[
        MovieBoxOverrideStore.keyFor(mediaId.toString(), mediaType == "tv")
    ]?.takeIf { it.type == if (mediaType == "tv") "series" else "movie" }
    var showOverrideSheet by remember { mutableStateOf(false) }
    var showOverrideInfo by remember { mutableStateOf(false) }

    var menuExpanded by remember { mutableStateOf(false) }
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
    val likeScope = rememberCoroutineScope()
    // Bumped on every tap of the resume button; the season list answers it.
    var resumeRequest by remember { mutableIntStateOf(0) }
    // The jump can take a moment on a long season: the button shows a spinner
    // until the list reports that it has arrived.
    var resumeLoading by remember { mutableStateOf(false) }
    // Where the scrolling column starts on screen, so the season list can work out
    // the exact content offset of the resume row before scrolling once.
    var scrollViewportTop by remember { mutableFloatStateOf(0f) }
    val continueWatchingNow by viewModel.continueWatching.collectAsStateWithLifecycle()
    val resumeItem = remember(continueWatchingNow, mediaId, mediaType) {
        // A film and a series can share a numeric TMDB id; the
        // resume row must be this page's type, not the other's.
        continueWatchingNow.firstOrNull {
            it.parentId == mediaId.toString() && it.mediaType == mediaType
        }
    }
    // Where the resume episode sits relative to the screen, reported by the
    // season list as he scrolls. Null until the list first answers; the
    // button then points down, where the episodes are.
    var resumePlacement by remember(mediaId) {
        mutableStateOf<ResumePlacement?>(null)
    }
    // The season that placement was measured in: after switching seasons a
    // stale answer must not hide or mis-point the button while the new
    // season is still loading.
    var resumePlacementSeason by remember(mediaId) { mutableIntStateOf(-1) }
    var overrideSheetMessage by remember { mutableStateOf<String?>(null) }

    val originalTitle = remember(mediaType, movieDetailsMap[mediaId], tvDetailsMap[mediaId]) {
        if (mediaType == "movie") {
            (movieDetailsMap[mediaId] as? RequestState.Success)?.data?.originalTitle.orEmpty()
        } else {
            (tvDetailsMap[mediaId] as? RequestState.Success)?.data?.originalName.orEmpty()
        }
    }
    val detailImageUrls: Pair<String, String>? = remember(
        mediaType,
        movieDetailsMap[mediaId],
        tvDetailsMap[mediaId]
    ) {
        if (mediaType == "movie") {
            val movie = (movieDetailsMap[mediaId] as? RequestState.Success)?.data
            val poster = movie?.posterPath?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/original$it" }
            val backdrop = movie?.backdropPath?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/original$it" }
            if (poster != null) poster to (backdrop ?: poster) else null
        } else {
            val tv = (tvDetailsMap[mediaId] as? RequestState.Success)?.data
            val poster = tv?.posterPath?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/original$it" }
            val backdrop = tv?.backdropPath?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/original$it" }
            if (poster != null) poster to (backdrop ?: poster) else null
        }
    }

    val favoriteFlow = remember(mediaId, mediaType) {
        viewModel.isItemInWatchlist(mediaId.toString(), mediaType)
    }
    val isFavorited by favoriteFlow.collectAsStateWithLifecycle(initialValue = false)

    val openSubtitleSheet: () -> Unit = {
        if (mediaType == "movie") {
            val state = movieDetailsMap[mediaId]
            if (state is RequestState.Success) {
                val movie = state.data
                subtitleSheetTmdbId = movie.id.toString()
                subtitleSheetIsTv = false
                subtitleSheetSeason = 0
                subtitleSheetEpisode = 0
                subtitleSheetTitle = movie.title ?: ""
                subtitleSheetPoster = movie.posterPath ?: ""
                showSubtitleSheet = true
            }
        } else {
            val state = tvDetailsMap[mediaId]
            if (state is RequestState.Success) {
                val tv = state.data
                subtitleSheetTmdbId = tv.id.toString()
                subtitleSheetIsTv = true
                subtitleSheetSeason = selectedTvSeason
                subtitleSheetEpisode = 1
                subtitleSheetTitle = tv.name ?: ""
                subtitleSheetPoster = tv.posterPath ?: ""
                showSubtitleSheet = true
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            topBar = { },
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Floating back button over the backdrop, shared with the other detail page.
                DetailBackButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .zIndex(1f)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )

                // Floating action capsule: share / subtitles / favorite
                if (watchlistTarget != null && shareTarget != null) {
                    DetailActionCapsule(
                        expanded = menuExpanded,
                        onExpandedChange = { menuExpanded = it },
                        viewModel = viewModel,
                        isInMyList = isFavorited,
                        onToggleMyList = {
                            viewModel.toggleWatchlist(
                                id = watchlistTarget.id,
                                title = watchlistTarget.title,
                                posterPath = watchlistTarget.posterPath,
                                mediaType = watchlistTarget.mediaType,
                                rating = watchlistTarget.rating
                            )
                        },
                        onSaveWithStatus = { status ->
                            viewModel.saveToWatchlistWithStatus(
                                watchlistTarget.id, watchlistTarget.title,
                                watchlistTarget.posterPath,
                                watchlistTarget.mediaType,
                                watchlistTarget.rating, status
                            )
                        },
                        isTvSeries = watchlistTarget.mediaType == "tv",
                        onShare = {
                            pendingShare = shareTarget
                            showShareSheet = true
                        },
                        onDownloadSubtitle = openSubtitleSheet,
                        posterUrl = detailImageUrls?.first,
                        backdropUrl = detailImageUrls?.second,
                        imageTitle = watchlistTarget.title,
                        onViewImage = onViewImage,
                        extraMenuItems = listOf(
                            AppMenuItem(
                                label = "تخصيص النتيجة",
                                icon = Icons.Outlined.SyncAlt,
                                onClick = {
                                    overrideSheetMessage = null
                                    showOverrideSheet = true
                                }
                            )
                        ),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .zIndex(1f)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        if (currentMovieBoxOverride != null) {
                            DetailCapsuleAction(
                                icon = Icons.Outlined.Link,
                                contentDescription = "نتيجة MovieBox مخصّصة",
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = { showOverrideInfo = true }
                            )
                        }
                    }
                }
                // Out of sight is exactly when it is useful: one tap moves the
                // page to the episode he stopped on. It hides while that
                // episode is on screen, and its arrow faces the episode —
                // up or down in this season, sideways for another season.
                if (mediaType == "tv" && resumeItem != null) {
                    val placement = if (resumeItem.season != selectedTvSeason) {
                        ResumePlacement(
                            rowOnScreen = false,
                            direction = if (resumeItem.season < selectedTvSeason) {
                                ResumeDirection.Right
                            } else {
                                ResumeDirection.Left
                            }
                        )
                    } else if (resumePlacementSeason == selectedTvSeason) {
                        resumePlacement
                    } else {
                        null
                    }
                    ResumeEpisodeButton(
                        visible = placement?.rowOnScreen != true || resumeLoading,
                        direction = placement?.direction ?: ResumeDirection.Down,
                        loading = resumeLoading,
                        onClick = {
                            resumeLoading = true
                            likeScope.launch {
                                val item = resumeItem
                                if (selectedTvSeason != item.season) {
                                    selectedTvSeason = item.season
                                    kotlinx.coroutines.delay(450)
                                }
                                resumeRequest++
                                // Safety net: never leave the spinner turning.
                                kotlinx.coroutines.delay(4000)
                                resumeLoading = false
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 22.dp)
                            .zIndex(2f)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { scrollViewportTop = it.positionInRoot().y }
                        .verticalScroll(scrollState)
                        .padding(bottom = 44.dp)
                ) {
                    if (mediaType == "movie") {
                        val state = movieDetailsMap[mediaId] ?: RequestState.Loading
                        when (state) {
                            is RequestState.Success -> {
                                val movie = state.data
                                val activeLocalDownload = downloadsList.find { it.id == movie.id.toString() && it.status == "completed" }
                                val activeLocalFilePath = activeLocalDownload?.localFilePath ?: ""

                                    val movieCertState = movieCertificationsMap[movie.id]
                                    val movieCertification = if (movieCertState is RequestState.Success) movieCertState.data else null
                                    val movieSimState = movieSimilarMap[movie.id]
                                    val movieSimilarList = if (movieSimState is RequestState.Success) movieSimState.data else emptyList()
                                    MovieDetailContent(
                                        movie = movie,
                                        certification = movieCertification,
                                        similarShows = movieSimilarList,
                                        viewModel = viewModel,
                                        isPlayerPlaying = false,
                                        onPlayClick = {
                                            onNavigateToPlayer(movie.id.toString(), movie.title ?: "فيلم", activeLocalFilePath)
                                        },
                                        onDownloadClick = { id, title, poster, type ->
                                            pendingDownloadId = id
                                            pendingDownloadTitle = title
                                            pendingDownloadPoster = poster
                                            pendingDownloadMediaType = type
                                            pendingDownloadSeason = 0
                                            pendingDownloadEpisode = 0
                                            pendingDownloadYear = movie.releaseDate?.take(4)?.toIntOrNull()
                                            showMovieBoxSheet = true
                                        },
                                        onNavigateToDetails = { id, type -> onNavigateToDetails(id, type) },
                                        onOpenSimilar = { onOpenSimilar(mediaId, mediaType) },
                                        likeAction = {
                                            DetailLikeAction(
                                                workId = mediaId.toString(),
                                                mediaType = mediaType,
                                                title = watchlistTarget?.title ?: "",
                                                posterPath = watchlistTarget?.posterPath ?: "",
                                                viewModel = viewModel
                                            )
                                        }
                                    )
                            }
                            is RequestState.Loading -> DetailSkeleton()
                            is RequestState.Error -> ErrorContent(state.message, onRetry = {
                                com.aria.stream.utils.NetworkMonitor.requestRetry()
                                if (mediaType == "movie") viewModel.fetchMovieDetails(mediaId)
                                else viewModel.fetchTvDetails(mediaId)
                            })
                            else -> {}
                        }
                    } else {
                        val state = tvDetailsMap[mediaId] ?: RequestState.Loading
                        when (state) {
                            is RequestState.Success -> {
                                val tv = state.data
                                    val tvCertState = tvContentRatingsMap[tv.id]
                                    val tvCertification = if (tvCertState is RequestState.Success) tvCertState.data else null
                                    val tvSimState = tvSimilarMap[tv.id]
                                    val tvSimilarList = if (tvSimState is RequestState.Success) tvSimState.data else emptyList()
                                    TvDetailContent(
                                        scrollState = scrollState,
                                        onViewEpisodeStill = { url, epTitle ->
                                            onViewImage(url, epTitle, "backdrop")
                                        },
                                        tv = tv,
                                        certification = tvCertification,
                                        similarShows = tvSimilarList,
                                        viewModel = viewModel,
                                        seasonDetailsMap = seasonDetailsMap,
                                        resumeRequest = resumeRequest,
                                        scrollViewportTop = scrollViewportTop,
                                        onResumeHandled = { resumeLoading = false },
                                        onResumePlacementChanged = { placement ->
                                            if (placement != null) {
                                                resumePlacement = placement
                                                resumePlacementSeason = selectedTvSeason
                                            }
                                        },
                                        selectedSeasonNumber = selectedTvSeason,
                                        onSeasonSelected = { selectedTvSeason = it },
                                        isPlayerPlaying = false,
                                        onPlayEpisode = { s, e ->
                                            val activeId = "${tv.id}-s$s-e$e"
                                            val activeLocalDownload = downloadsList.find { it.id == activeId && it.status == "completed" }
                                            val activeLocalFilePath = activeLocalDownload?.localFilePath ?: ""
                                            val episodeTitle = "${tv.name ?: "مسلسل"} - الموسم $s الحلقة $e"
                                            onNavigateToPlayer(activeId, episodeTitle, activeLocalFilePath)
                                        },
                                        onDownloadEpisode = { id, title, poster, type, stillPath, s, ep ->
                                            pendingDownloadId = id
                                            pendingDownloadTitle = title
                                            pendingDownloadPoster = poster
                                            pendingDownloadStillPath = stillPath
                                            pendingDownloadMediaType = type
                                            pendingDownloadSeason = s
                                            pendingDownloadEpisode = ep
                                            pendingDownloadYear = tv.firstAirDate?.take(4)?.toIntOrNull()
                                            showMovieBoxSheet = true
                                        },
                                        onDownloadFullSeries = {
                                            pendingDownloadId = tv.id.toString()
                                            pendingDownloadTitle = tv.name ?: ""
                                            pendingDownloadPoster = tv.posterPath ?: ""
                                            pendingDownloadMediaType = "tv"
                                            pendingDownloadSeason = 0
                                            pendingDownloadEpisode = 0
                                            pendingDownloadYear = tv.firstAirDate?.take(4)?.toIntOrNull()
                                            showMovieBoxSheet = true
                                        },
                                        onSubtitleDownloadClick = { id, title, poster, season, episode ->
                                            subtitleSheetTmdbId = id
                                            subtitleSheetIsTv = true
                                            subtitleSheetSeason = season
                                            subtitleSheetEpisode = episode
                                            subtitleSheetTitle = title
                                            subtitleSheetPoster = poster
                                            showSubtitleSheet = true
                                        },
                                        onNavigateToDetails = { id, type -> onNavigateToDetails(id, type) },
                                        onOpenSimilar = { onOpenSimilar(mediaId, mediaType) },
                                        likeAction = {
                                            DetailLikeAction(
                                                workId = mediaId.toString(),
                                                mediaType = mediaType,
                                                title = watchlistTarget?.title ?: "",
                                                posterPath = watchlistTarget?.posterPath ?: "",
                                                viewModel = viewModel
                                            )
                                        }
                                    )
                            }
                            is RequestState.Loading -> DetailSkeleton()
                            is RequestState.Error -> ErrorContent(state.message, onRetry = {
                                com.aria.stream.utils.NetworkMonitor.requestRetry()
                                if (mediaType == "movie") viewModel.fetchMovieDetails(mediaId)
                                else viewModel.fetchTvDetails(mediaId)
                            })
                            else -> {}
                        }
                    }
                }

                // Transparent tap-catcher: it paints nothing at all. It sits above the
                // page and below the capsule (zIndex 0.5 against the capsule's 1), so a
                // tap outside the open menu closes it, and a drag is swallowed instead of
                // scrolling the page behind it.
                if (menuExpanded) {
                    MenuDismissLayer(
                        onDismiss = { menuExpanded = false },
                        modifier = Modifier.zIndex(0.5f)
                    )
                }
            }
        }

        // CUSTOM iOS PREMIUM QUALITY SELECTION BOTTOM SHEET / CARD DIALOG
        if (showMovieBoxSheet) {
            val downloadOverride = movieBoxOverrides[
                MovieBoxOverrideStore.keyFor(
                    pendingDownloadId, pendingDownloadMediaType == "tv"
                )
            ]?.takeIf {
                    it.type == if (pendingDownloadMediaType == "tv") {
                        "series"
                    } else {
                        "movie"
                    }
                }
            val episodeStillPaths = remember(seasonDetailsMap) {
                val map = mutableMapOf<Pair<Int, Int>, String>()
                seasonDetailsMap.values.forEach { st ->
                    if (st is RequestState.Success) {
                        val seasonNum = st.data.seasonNumber
                        st.data.episodes?.forEach { ep ->
                            if (!ep.stillPath.isNullOrEmpty()) {
                                map[seasonNum to ep.episodeNumber] = ep.stillPath!!
                            }
                        }
                    }
                }
                map
            }
            MovieBoxDownloadSheet(
                movieTitle = if (pendingDownloadMediaType == "movie") pendingDownloadTitle else pendingDownloadTitle.split(" - ").firstOrNull()?.trim() ?: pendingDownloadTitle,
                movieYear = pendingDownloadYear,
                mediaType = pendingDownloadMediaType,
                seasonInfo = if (pendingDownloadMediaType == "tv") {
                    val mapped = downloadOverride?.seasonOverride
                        ?: pendingDownloadSeason.takeIf { it > 0 }
                    mapped?.takeIf { it > 0 }
                } else null,
                episodeInfo = if (pendingDownloadMediaType == "tv" && pendingDownloadEpisode > 0) {
                    pendingDownloadEpisode + (downloadOverride?.episodeOffset ?: 0)
                } else null,
                viewModel = movieBoxViewModel,
                overrideSubjectId = downloadOverride?.subjectId,
                onDismissRequest = { showMovieBoxSheet = false },
                onTryOtherMethod = { showMovieBoxSheet = false },
                onRequestOverride = {
                    showMovieBoxSheet = false
                    overrideSheetMessage = "لم يتم العثور على روابط لهذا العمل على MovieBox. اختَر النتيجة الصحيحة من القائمة."
                    showOverrideSheet = true
                },
                episodeStillPaths = episodeStillPaths,
                onDownloadClick = { url, quality, s, ep, still, headers, expectedSize ->
                    viewModel.requestDownload(
                        mediaId = pendingDownloadId,
                        title = pendingDownloadTitle,
                        posterPath = pendingDownloadPoster,
                        stillPath = still,
                        mediaType = pendingDownloadMediaType,
                        season = if (pendingDownloadMediaType == "tv") s else 0,
                        episode = if (pendingDownloadMediaType == "tv") ep else 0,
                        quality = quality,
                        customUrl = url,
                        customHeaders = headers,
                        expectedSizeBytes = expectedSize
                    )
                    showMovieBoxSheet = false
                }
            )
        }

        // SUBTITLE DOWNLOAD BOTTOM SHEET
        if (showSubtitleSheet) {
            SubtitleDownloadSheet(
                workId = subtitleSheetTmdbId,
                title = subtitleSheetTitle,
                posterPath = subtitleSheetPoster,
                isTv = subtitleSheetIsTv,
                season = subtitleSheetSeason,
                episode = subtitleSheetEpisode,
                viewModel = viewModel,
                onDismiss = { showSubtitleSheet = false }
            )
        }

        // MANUAL MOVIEBOX MATCH SHEETS
        MovieBoxOverrideSheet(
            visible = showOverrideSheet,
            parentTmdbId = mediaId.toString(),
            originalTitle = originalTitle,
            displayTitle = watchlistTarget?.title ?: "",
            isTv = mediaType == "tv",
            viewModel = viewModel,
            message = overrideSheetMessage,
            onDismiss = { showOverrideSheet = false }
        )

        if (currentMovieBoxOverride != null) {
            MovieBoxOverrideInfoSheet(
                visible = showOverrideInfo,
                parentTmdbId = mediaId.toString(),
                isTv = mediaType == "tv",
                tmdbTitle = watchlistTarget?.title ?: "",
                tmdbPosterUrl = watchlistTarget?.posterPath ?: "",
                viewModel = viewModel,
                onDismiss = { showOverrideInfo = false }
            )
        }

        // SHARE SHEET (same feature used by long-press on show cards)
        pendingShare?.let { target ->
            ShowShareSheet(
                visible = showShareSheet,
                title = target.title,
                id = target.id,
                mediaType = target.mediaType,
                onDismiss = { showShareSheet = false },
                onNativeShare = { url ->
                    shareShowUrl(shareContext, target.title, url)
                    showShareSheet = false
                }
            )
        }
    }
}
