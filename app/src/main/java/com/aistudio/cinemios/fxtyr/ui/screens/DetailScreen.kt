package com.aistudio.cinemios.fxtyr.ui.screens

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.aistudio.cinemios.fxtyr.ui.components.rememberPressState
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
import com.aistudio.cinemios.fxtyr.data.social.SocialRepository
import com.aistudio.cinemios.fxtyr.ui.components.social.LikersSheet
import com.aistudio.cinemios.fxtyr.ui.theme.PaletteMutedRed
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.aistudio.cinemios.fxtyr.data.remote.*
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import com.aistudio.cinemios.fxtyr.ui.components.ShowShareSheet
import com.aistudio.cinemios.fxtyr.ui.components.shareShow
import com.aistudio.cinemios.fxtyr.ui.components.shareShowUrl
import com.aistudio.cinemios.fxtyr.ui.components.detail.*
import com.aistudio.cinemios.fxtyr.ui.components.moviebox.MovieBoxOverrideInfoSheet
import com.aistudio.cinemios.fxtyr.ui.components.moviebox.MovieBoxOverrideSheet
import com.aistudio.cinemios.fxtyr.ui.components.VideoPlayerView
import com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieViewModel
import com.aistudio.cinemios.fxtyr.ui.viewmodel.RequestState
import com.aistudio.cinemios.fxtyr.ui.components.StatusPickerSheet
import com.aistudio.cinemios.fxtyr.ui.components.SubtitleSourceSheet
import com.aistudio.cinemios.fxtyr.ui.components.moviebox.MovieBoxDownloadSheet
import com.aistudio.cinemios.fxtyr.data.remote.moviebox.viewmodel.MovieBoxViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aistudio.cinemios.fxtyr.ui.viewmodel.ViewModelFactory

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
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    // Loaded states
    val movieDetailsMap by viewModel.movieDetails.collectAsState()
    val tvDetailsMap by viewModel.tvDetails.collectAsState()
    val seasonDetailsMap by viewModel.seasonDetails.collectAsState()
    val downloadsList by viewModel.downloads.collectAsState(initial = emptyList())
    val movieCertificationsMap by viewModel.movieCertifications.collectAsState()
    val tvContentRatingsMap by viewModel.tvContentRatings.collectAsState()
    val movieSimilarMap by viewModel.movieSimilar.collectAsState()
    val movieRecommendationsMap by viewModel.movieRecommendations.collectAsState()
    val tvSimilarMap by viewModel.tvSimilar.collectAsState()
    val tvRecommendationsMap by viewModel.tvRecommendations.collectAsState()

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
            viewModel.fetchMovieRecommendations(mediaId)
        } else {
            viewModel.fetchTvDetails(mediaId)
            viewModel.fetchTvContentRating(mediaId)
            viewModel.fetchTvSimilar(mediaId)
            viewModel.fetchTvRecommendations(mediaId)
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
    val movieBoxOverrides by viewModel.movieBoxOverrides.collectAsState()
    val currentMovieBoxOverride = movieBoxOverrides[mediaId.toString()]
    var showOverrideSheet by remember { mutableStateOf(false) }
    var showOverrideInfo by remember { mutableStateOf(false) }

    // Likes on this TMDB title, stored in Firestore (one document per account).
    var currentUid by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser?.uid) }
    var isLiked by remember { mutableStateOf(false) }
    var likeCount by remember { mutableStateOf(0) }
    var showLikers by remember { mutableStateOf(false) }
    var showLikeAuthSheet by remember { mutableStateOf(false) }
    val likeMediaKey = remember(mediaType, mediaId) {
        SocialRepository.mediaKey(mediaType, mediaId.toString())
    }
    val likeScope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { currentUid = it.currentUser?.uid }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(likeMediaKey, currentUid) {
        try {
            val state = SocialRepository.loadLikeState(likeMediaKey)
            isLiked = state.liked
            likeCount = state.count
        } catch (_: Exception) {
            // offline, or the rules are not deployed yet: leave the heart neutral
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
                val fresh = SocialRepository.loadLikeState(likeMediaKey)
                isLiked = fresh.liked
                likeCount = fresh.count
            } catch (e: Exception) {
                isLiked = !next
                likeCount = (likeCount + if (next) -1 else 1).coerceAtLeast(0)
                Toast.makeText(shareContext, e.message ?: "تعذّر تحديث اللايك", Toast.LENGTH_SHORT).show()
            }
        }
    }
    var overrideSheetMessage by remember { mutableStateOf<String?>(null) }

    // An override that arrived inside a shared link (see IncomingSharedOverride).
    var incomingSharedOverride by remember { mutableStateOf<com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieBoxOverride?>(null) }
    LaunchedEffect(mediaId) {
        val payload = com.aistudio.cinemios.fxtyr.utils.IncomingSharedOverride.pending ?: return@LaunchedEffect
        if (payload.tmdbId != mediaId.toString()) return@LaunchedEffect
        com.aistudio.cinemios.fxtyr.utils.IncomingSharedOverride.pending = null
        val details = viewModel.movieBoxRepository.itemDetails(payload.subjectId).getOrNull()
        val incoming = com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieBoxOverride(
            subjectId = payload.subjectId,
            title = details?.title.orEmpty(),
            posterUrl = details?.posterUrl.orEmpty(),
            type = details?.type ?: if (mediaType == "tv") "series" else "movie",
            seasonOverride = payload.season,
            episodeOffset = payload.episodeOffset ?: 0,
            createdAt = System.currentTimeMillis()
        )
        val existing = viewModel.movieBoxOverrideFor(mediaId.toString())
        when {
            existing == null -> {
                viewModel.setMovieBoxOverride(mediaId.toString(), incoming)
                Toast.makeText(shareContext, "تم تطبيق تخصيص المُرسل", Toast.LENGTH_SHORT).show()
            }
            // Never replace the receiver's own pick without asking.
            existing.subjectId != incoming.subjectId -> incomingSharedOverride = incoming
        }
    }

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
    val isFavorited by favoriteFlow.collectAsState(initial = false)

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
                // Floating back button — same refined border as the seePlus top bar
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .zIndex(1f)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = IosIcons.ChevronRight,
                            contentDescription = "رجوع",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                // Floating action capsule: share / subtitles / favorite
                if (watchlistTarget != null && shareTarget != null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .zIndex(1f)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .height(40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(50)
                            )
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DetailLikeAction(
                            liked = isLiked,
                            count = likeCount,
                            onToggle = { toggleLike() },
                            onLongPress = {
                                if (likeCount > 0) showLikers = true else toggleLike()
                            }
                        )
                        DetailCapsuleAction(
                            icon = IosIcons.Share,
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
                            icon = IosIcons.ClosedCaptions,
                            contentDescription = "تحميل ترجمة",
                            tint = MaterialTheme.colorScheme.onBackground,
                            onClick = openSubtitleSheet
                        )
                        DetailCapsuleAction(
                            icon = if (isFavorited) IosIcons.BookmarkFilled else IosIcons.Bookmark,
                            contentDescription = "قائمة المشاهدة",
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
                        Box {
                            DetailCapsuleAction(
                                icon = Icons.Default.MoreVert,
                                contentDescription = "خيارات",
                                tint = MaterialTheme.colorScheme.onBackground,
                                onClick = { showPosterMenu = true }
                            )
                            PosterActionsMenu(
                                expanded = showPosterMenu,
                                onDismiss = { showPosterMenu = false },
                                onViewPoster = {
                                    detailImageUrls?.let {
                                        onViewImage(it.first, watchlistTarget?.title ?: "", "poster")
                                    }
                                },
                                onViewBackdrop = {
                                    detailImageUrls?.let {
                                        onViewImage(it.second, watchlistTarget?.title ?: "", "backdrop")
                                    }
                                },
                                showImageActions = detailImageUrls != null,
                                extraActions = listOf(
                                    AppMenuAction("تخصيص النتيجة", Icons.Outlined.SyncAlt) {
                                        overrideSheetMessage = null
                                        showOverrideSheet = true
                                    }
                                )
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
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
                                    val movieRecState = movieRecommendationsMap[movie.id]
                                    val movieRecommendationsList = if (movieRecState is RequestState.Success) movieRecState.data else emptyList()

                                    MovieDetailContent(
                                        movie = movie,
                                        certification = movieCertification,
                                        similarShows = movieSimilarList,
                                        recommendations = movieRecommendationsList,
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
                                        onNavigateToDetails = { id, type -> onNavigateToDetails(id, type) }
                                    )
                            }
                            is RequestState.Loading -> DetailSkeleton()
                            is RequestState.Error -> ErrorContent(state.message)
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
                                    val tvRecState = tvRecommendationsMap[tv.id]
                                    val tvRecommendationsList = if (tvRecState is RequestState.Success) tvRecState.data else emptyList()

                                    TvDetailContent(
                                        onViewEpisodeStill = { url, epTitle ->
                                            onViewImage(url, epTitle, "backdrop")
                                        },
                                        tv = tv,
                                        certification = tvCertification,
                                        similarShows = tvSimilarList,
                                        recommendations = tvRecommendationsList,
                                        viewModel = viewModel,
                                        seasonDetailsMap = seasonDetailsMap,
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
                                        onNavigateToDetails = { id, type -> onNavigateToDetails(id, type) }
                                    )
                            }
                            is RequestState.Loading -> DetailSkeleton()
                            is RequestState.Error -> ErrorContent(state.message)
                            else -> {}
                        }
                    }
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
            val defaultStatus by viewModel.defaultWatchStatus.collectAsState()
            StatusPickerSheet(
                currentDefault = defaultStatus,
                onDismiss = { showStatusPicker = false; pendingWatchlist = null },
                onStatusSelected = { status ->
                    viewModel.saveToWatchlistWithStatus(p.id, p.title, p.posterPath, p.mediaType, p.rating, status)
                    showStatusPicker = false
                    pendingWatchlist = null
                    Toast.makeText(context, "تم الحفظ بـ \"$status\"", Toast.LENGTH_SHORT).show()
                },
                onSetAsDefault = { status ->
                    viewModel.setDefaultWatchStatus(status)
                }
            )
        }

        // SUBTITLE DOWNLOAD BOTTOM SHEET
        if (showSubtitleSheet) {
            val sheetState = rememberModalBottomSheetState(
                skipPartiallyExpanded = true,
                confirmValueChange = { it != SheetValue.Hidden }  // Block swipe-to-dismiss; close only via X button
            )
            ModalBottomSheet(
                onDismissRequest = { },
                sheetState = sheetState,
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
                            val msg = if (count > 1) "تم تحميل $count ترجمة ($releaseName)"
                                      else "تم تحميل الترجمة ($releaseName)"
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

        incomingSharedOverride?.let { incoming ->
            AlertDialog(
                onDismissRequest = { incomingSharedOverride = null },
                title = { Text("تخصيص مختلف") },
                text = { Text("عندك تخصيص مختلف للعمل ده. تحب تستخدم تخصيص المُرسل بدل تخصيصك؟") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.setMovieBoxOverride(mediaId.toString(), incoming)
                        incomingSharedOverride = null
                        Toast.makeText(shareContext, "تم تطبيق تخصيص المُرسل", Toast.LENGTH_SHORT).show()
                    }) { Text("استخدام تخصيص المُرسل") }
                },
                dismissButton = {
                    TextButton(onClick = { incomingSharedOverride = null }) { Text("الإبقاء على تخصيصي") }
                }
            )
        }

        // SHARE SHEET (same feature used by long-press on show cards)
        pendingShare?.let { target ->
            ShowShareSheet(
                visible = showShareSheet,
                title = target.title,
                id = target.id,
                mediaType = target.mediaType,
                overrideSubjectId = movieBoxOverrides[target.id]?.subjectId,
                overrideSeason = movieBoxOverrides[target.id]?.seasonOverride,
                overrideEpisodeOffset = movieBoxOverrides[target.id]?.episodeOffset,
                onDismiss = { showShareSheet = false },
                onNativeShare = { url ->
                    shareShowUrl(shareContext, target.title, url)
                    showShareSheet = false
                }
            )
        }
    }
}

/**
 * Heart with the live like count. Tap likes or unlikes; a long press lists the
 * accounts that liked this title.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DetailLikeAction(
    liked: Boolean,
    count: Int,
    onToggle: () -> Unit,
    onLongPress: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (liked) 1.14f else 1f,
        animationSpec = tween(180),
        label = "likeScale"
    )
    Row(
        modifier = Modifier
            .height(40.dp)
            .clip(CircleShape)
            .combinedClickable(onClick = onToggle, onLongClick = onLongPress)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (liked) "إلغاء اللايك" else "لايك",
            tint = if (liked) PaletteMutedRed else MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .size(19.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
        if (count > 0) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = formatLikeCount(count),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (liked) PaletteMutedRed else MaterialTheme.colorScheme.onBackground
            )
        }
    }
}
