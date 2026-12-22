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
import com.aria.stream.ui.components.AppMenuCapsule
import com.aria.stream.ui.components.MenuDismissLayer
import com.aria.stream.ui.components.rememberPressState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.ui.graphics.graphicsLayer
import com.aria.stream.data.social.SocialRepository
import com.aria.stream.ui.components.social.LikersSheet
import com.aria.stream.ui.theme.PaletteMutedRed
import com.google.firebase.auth.FirebaseAuth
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
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.ui.components.StatusPickerSheet
import com.aria.stream.ui.components.SubtitleSourceSheet
import com.aria.stream.ui.components.moviebox.MovieBoxDownloadSheet
import com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aria.stream.ui.viewmodel.ViewModelFactory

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
    val scrollState = rememberScrollState()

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

    // Status picker sheet state
    var showStatusPicker by remember { mutableStateOf(false) }
    var pendingWatchlist by remember { mutableStateOf<PendingWatchlist?>(null) }

    // Share sheet state
    var showShareSheet by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }

    // Selected season is hoisted so the floating subtitle action targets the same season
    val loadedTvDetails = (tvDetailsMap[mediaId] as? RequestState.Success)?.data
    var selectedTvSeason by remember(mediaId, loadedTvDetails?.id) {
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

    // Original-quality poster/backdrop for the header three-dots image menu.
    var showPosterMenu by remember { mutableStateOf(false) }

    // Manual MovieBox match for this title (keyed by the TMDB id).
    val movieBoxOverrides by viewModel.movieBoxOverrides.collectAsStateWithLifecycle()
    val currentMovieBoxOverride = movieBoxOverrides[mediaId.toString()]
    var showOverrideSheet by remember { mutableStateOf(false) }
    var showOverrideInfo by remember { mutableStateOf(false) }

    // Likes on this TMDB title, stored in Firestore (one document per account).
    var currentUid by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser?.uid) }
    var isLiked by remember { mutableStateOf(false) }
    var likeCount by remember { mutableStateOf(0) }
    var likeCountLoading by remember { mutableStateOf(true) }
    var showLikers by remember { mutableStateOf(false) }
    var showLikeAuthSheet by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
    val likeMediaKey = remember(mediaType, mediaId) {
        SocialRepository.mediaKey(mediaType, mediaId.toString())
    }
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
    val resumeItem = remember(continueWatchingNow, mediaId) {
        continueWatchingNow.firstOrNull { it.parentId == mediaId.toString() }
    }

    DisposableEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { currentUid = it.currentUser?.uid }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    // A listener rather than a one-shot read: the heart and the number follow
    // other accounts liking the same title while the page is open, and the first
    // emission comes from the local cache when the device is offline.
    LaunchedEffect(likeMediaKey, currentUid) {
        if (currentUid == null) {
            isLiked = false
            likeCount = 0
            likeCountLoading = false
            return@LaunchedEffect
        }
        likeCountLoading = true
        try {
            SocialRepository.observeLikeState(likeMediaKey).collect { state ->
                isLiked = state.liked
                likeCount = state.count
                likeCountLoading = false
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            // offline, or the rules are not deployed yet: leave the heart neutral
            likeCountLoading = false
        }
    }

    fun toggleLike() {
        if (currentUid == null) {
            showLikeAuthSheet = true
            return
        }
        val target = watchlistTarget ?: return
        val next = !isLiked
        isLiked = next
        likeCount = (likeCount + if (next) 1 else -1).coerceAtLeast(0)
        likeScope.launch {
            try {
                SocialRepository.setLiked(
                    mediaKey = likeMediaKey,
                    tmdbId = mediaId.toString(),
                    mediaType = mediaType,
                    title = target.title,
                    posterPath = target.posterPath,
                    liked = next
                )
                // The listener above lands the confirmed state and count; this
                // only keeps the local mirror in step for "أعجبني".
                if (next) {
                    viewModel.recordLike(
                        mediaKey = likeMediaKey,
                        tmdbId = mediaId.toString(),
                        mediaType = mediaType,
                        title = target.title,
                        posterPath = target.posterPath
                    )
                } else {
                    viewModel.forgetLike(likeMediaKey)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                isLiked = !next
                likeCount = (likeCount + if (next) -1 else 1).coerceAtLeast(0)
                Toast.makeText(shareContext, userMessageFor(e, "تعذّر تحديث اللايك"), Toast.LENGTH_SHORT).show()
            }
        }
    }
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

    val favoriteFlow = remember(mediaId) { viewModel.isItemInWatchlist(mediaId.toString()) }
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
                    AppMenuCapsule(
                        expanded = menuExpanded,
                        onExpandedChange = { menuExpanded = it },
                        items = listOfNotNull(
                            if (detailImageUrls != null) AppMenuItem(
                                label = "عرض البوستر",
                                icon = Icons.Outlined.Image,
                                onClick = {
                                    detailImageUrls?.let {
                                        onViewImage(it.first, watchlistTarget?.title ?: "", "poster")
                                    }
                                }
                            ) else null,
                            if (detailImageUrls != null) AppMenuItem(
                                label = "عرض الغلاف",
                                icon = Icons.Outlined.Landscape,
                                onClick = {
                                    detailImageUrls?.let {
                                        onViewImage(it.second, watchlistTarget?.title ?: "", "backdrop")
                                    }
                                }
                            ) else null,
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
                        DetailCapsuleAction(
                            icon = AriaIcons.Share,
                            contentDescription = "مشاركة العرض",
                            tint = MaterialTheme.colorScheme.onBackground,
                            onClick = {
                                shareTarget?.let {
                                    pendingShare = it
                                    showShareSheet = true
                                }
                            }
                        )
                        DetailCapsuleAction(
                            icon = AriaIcons.ClosedCaptions,
                            contentDescription = "تنزيل ترجمة",
                            tint = MaterialTheme.colorScheme.onBackground,
                            onClick = openSubtitleSheet
                        )
                        DetailCapsuleAction(
                            icon = if (isFavorited) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
                            contentDescription = "قائمتي",
                            tint = if (isFavorited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                            onClick = {
                                watchlistTarget?.let {
                                    viewModel.toggleWatchlist(
                                        id = it.id,
                                        title = it.title,
                                        posterPath = it.posterPath,
                                        mediaType = it.mediaType,
                                        rating = it.rating
                                    )
                                }
                            },
                            onLongClick = {
                                watchlistTarget?.let {
                                    pendingWatchlist = it
                                    showStatusPicker = true
                                }
                            }
                        )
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
                // page to the episode he stopped on. It rises into place
                // and sinks away (1.4.2) instead of popping.
                androidx.compose.animation.AnimatedVisibility(
                    visible = mediaType == "tv" && resumeItem != null,
                    enter = androidx.compose.animation.slideInVertically(
                        initialOffsetY = { it },
                        animationSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.86f,
                            stiffness = 320f
                        )
                    ) + androidx.compose.animation.fadeIn(
                        androidx.compose.animation.core.tween(200)
                    ),
                    exit = androidx.compose.animation.slideOutVertically(
                        targetOffsetY = { it },
                        animationSpec = androidx.compose.animation.core.tween(240)
                    ) + androidx.compose.animation.fadeOut(
                        androidx.compose.animation.core.tween(200)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 22.dp)
                        .zIndex(2f)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                if (resumeLoading) return@clickable
                                resumeLoading = true
                                likeScope.launch {
                                    val item = resumeItem
                                    if (item == null) {
                                        resumeLoading = false
                                        return@launch
                                    }
                                    if (selectedTvSeason != item.season) {
                                        selectedTvSeason = item.season
                                        kotlinx.coroutines.delay(450)
                                    }
                                    resumeRequest++
                                    // Safety net: never leave the spinner turning.
                                    kotlinx.coroutines.delay(4000)
                                    resumeLoading = false
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (resumeLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "أكمل من حيث توقفت",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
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
                                            DetailLikeButton(
                                                liked = isLiked,
                                                count = likeCount,
                                                countLoading = likeCountLoading,
                                                onToggle = { toggleLike() },
                                                onLongPress = { showLikers = true }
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
                                            DetailLikeButton(
                                                liked = isLiked,
                                                count = likeCount,
                                                countLoading = likeCountLoading,
                                                onToggle = { toggleLike() },
                                                onLongPress = { showLikers = true }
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
            val downloadOverride = movieBoxOverrides[pendingDownloadId]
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
                onDownloadClick = { url, quality, s, ep, still, headers ->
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
                        customHeaders = headers
                    )
                    showMovieBoxSheet = false
                }
            )
        }

        // STATUS PICKER BOTTOM SHEET (long-press on bookmark)
        if (showStatusPicker && pendingWatchlist != null) {
            val p = pendingWatchlist!!
            val defaultStatus by viewModel.defaultWatchStatus.collectAsStateWithLifecycle()
            StatusPickerSheet(
                currentDefault = defaultStatus,
                onDismiss = { showStatusPicker = false; pendingWatchlist = null },
                onStatusSelected = { status ->
                    viewModel.saveToWatchlistWithStatus(p.id, p.title, p.posterPath, p.mediaType, p.rating, status)
                    showStatusPicker = false
                    pendingWatchlist = null
                    Toast.makeText(context, "تم الحفظ في قائمتي: ${com.aria.stream.utils.watchStatusLabel(status)}", Toast.LENGTH_SHORT).show()
                },
                onSetAsDefault = { status ->
                    viewModel.setDefaultWatchStatus(status)
                }
            )
        }

        // SUBTITLE DOWNLOAD BOTTOM SHEET
        if (showSubtitleSheet) {
            AriaSheet(
                onDismissRequest = { showSubtitleSheet = false },
                dragHandle = null,  // Remove default drag handle to avoid scroll conflicts
                containerColor = MaterialTheme.colorScheme.background
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(500.dp)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 32.dp)
                ) {
                    SubtitleSourceSheet(
                        tmdbId = subtitleSheetTmdbId,
                        isTv = subtitleSheetIsTv,
                        season = subtitleSheetSeason,
                        episode = subtitleSheetEpisode,
                        titleFallback = subtitleSheetTitle,
                        onNavigateBack = { showSubtitleSheet = false },
                        onSubtitleLoaded = { file, language, langCode, source, name, matchedEpisode, batchId ->
                            viewModel.saveSubtitleDownload(
                                tmdbId = subtitleSheetTmdbId,
                                title = subtitleSheetTitle,
                                posterPath = subtitleSheetPoster,
                                language = language,
                                languageCode = langCode,
                                source = source,
                                localFilePath = file.absolutePath,
                                mediaType = if (subtitleSheetIsTv) "tv" else "movie",
                                season = subtitleSheetSeason,
                                episode = if (matchedEpisode > 0) matchedEpisode else subtitleSheetEpisode,
                                fileName = name,
                                batchId = batchId,
                                releaseName = name
                            )
                            // Keep sheet open so user can download more subtitles
                        },
                        onBatchComplete = { batchId, count, releaseName ->
                            val msg = if (count > 1) "تم تنزيل $count ترجمة ($releaseName)"
                                      else "تم تنزيل الترجمة ($releaseName)"
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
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

        if (showLikers) {
            LikersSheet(
                mediaKey = likeMediaKey,
                totalCount = likeCount,
                onDismiss = { showLikers = false }
            )
        }

        if (showLikeAuthSheet) {
            AuthSheet(
                onDismiss = { showLikeAuthSheet = false },
                onSignedIn = { showLikeAuthSheet = false }
            )
        }

        if (currentMovieBoxOverride != null) {
            MovieBoxOverrideInfoSheet(
                visible = showOverrideInfo,
                parentTmdbId = mediaId.toString(),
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
