package com.aria.stream.ui.screens

import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.theme.AppIcons
import android.content.Context
import android.widget.Toast
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.aria.stream.ui.components.downloads.DownloadItemRow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.aria.stream.MainActivity
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.ui.components.IosIcons
import com.aria.stream.ui.components.moviebox.MovieBoxOverrideSheet
import com.aria.stream.ui.components.DownloadedSubtitleBrowser
import com.aria.stream.ui.components.SubtitleBatchCard
import com.aria.stream.ui.components.SubtitleDownloadViewType
import com.aria.stream.ui.components.SubtitleSourceSheet
import com.aria.stream.ui.components.player.DoubleTapSeekOverlay
import com.aria.stream.ui.components.player.PlayerEpisodeItem
import com.aria.stream.ui.components.player.PortraitPlayerBottomContent
import com.aria.stream.ui.components.player.PortraitPlayerVideoOverlay
import com.aria.stream.ui.components.player.SeekDirection
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.SubtitleHelper
import com.aria.stream.ui.viewmodel.SubtitleDownloader
import com.aria.stream.ui.viewmodel.SubtitleSources
import com.aria.stream.ui.viewmodel.SubtitleLine
import com.aria.stream.ui.viewmodel.SubtitleParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.roundToInt

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.player.SkipSegmentOverlay
import com.aria.stream.ui.components.episode.fillerKindAt
import com.aria.stream.ui.components.episode.EpisodeIndicators
import com.aria.stream.ui.components.episode.EpisodeBadges
import com.aria.stream.ui.components.episode.EpisodeLoadingRow
import com.aria.stream.ui.components.episode.rememberEpisodeWindowScroll
import com.aria.stream.ui.components.episode.EpisodeWindow
import com.aria.stream.ui.components.episode.EpisodeEarlierRow
import com.aria.stream.ui.components.episode.EPISODE_EARLIER_KEY
import com.aria.stream.ui.components.episode.fillerEpisodesBefore
import com.aria.stream.ui.screens.SubtitleWorkCard
import com.aria.stream.ui.screens.groupSubtitlesByWork

/** Which value the unified center overlay is currently displaying. */
private enum class AdjustMode { VOLUME, BRIGHTNESS }

/** Subtitle containers the parser can read from the canonical downloads directory. */
private val SUBTITLE_EXTENSIONS = listOf(".srt", ".vtt", ".ass", ".ssa")

/** The host of a media url, or "" when it cannot be read. */
private fun mediaHost(url: String): String =
    runCatching { java.net.URI(url).host }.getOrNull().orEmpty()

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun OfflinePlayerScreen(
    mediaId: String,
    title: String,
    localFilePath: String,
    viewModel: MovieViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? MainActivity
    val scope = rememberCoroutineScope()

    // Always portrait, streaming or offline: an offline episode used to open
    // straight into landscape, which was not what he expected from a player.
    var isPortrait by remember { mutableStateOf(true) }

    // Keep Screen On & Reset Orientation on dispose
    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val insetsController = WindowInsetsControllerCompat(act.window, act.window.decorView)
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Dynamic orientation based on isPortrait (system bars are handled below)
    LaunchedEffect(isPortrait) {
        activity?.let { act ->
            act.requestedOrientation = if (isPortrait) {
                ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    // --- Pause video when app goes to background ---
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // Will be handled by exoPlayer reference below
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler {
        if (!isPortrait) {
            isPortrait = true
        } else {
            onBack()
        }
    }

    val prefs = context.getSharedPreferences("player_prefs", android.content.Context.MODE_PRIVATE)

    var showControls by remember { mutableStateOf(true) }
    // Where the subtitle now playing came from (source, its name, manual or automatic).
    var subtitleProvenance by remember { mutableStateOf<SubtitleProvenance?>(null) }
    // Landscape quality menu lives here so the system-bar effect can watch it.
    var landscapeQualityMenuExpanded by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var totalDuration by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var isSpeedUp by remember { mutableStateOf(false) }
    var wasLongPress by remember { mutableStateOf(false) }

    // Volume & Brightness Controls
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    var currentVolume by remember { mutableStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var volumeFraction by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()) }
    val initialBrightness = activity?.window?.attributes?.screenBrightness?.let { if (it < 0f) 0.5f else it } ?: 0.5f
    var currentBrightness by remember { mutableFloatStateOf(initialBrightness) }
    // Unified volume/brightness overlay state
    // mode == null means "overlay not shown"; AdjustMode.VOLUME/BRIGHTNESS picks icon + bar fill source
    var showAdjustOverlay by remember { mutableStateOf(false) }
    var adjustMode by remember { mutableStateOf<AdjustMode?>(null) }
    // overlayHideTrigger increments on every pointer-up of a DRAG_VOLUME/DRAG_BRIGHTNESS gesture.
    // The LaunchedEffect keyed on it auto-cancels the prior coroutine and starts a fresh 2s countdown.
    var overlayHideTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(overlayHideTrigger) {
        if (overlayHideTrigger > 0) {
            delay(2000)
            showAdjustOverlay = false
        }
    }

    // Double-tap seek visual feedback (YouTube style)
    var seekOverlayDirection by remember { mutableStateOf<SeekDirection?>(null) }
    var seekOverlaySeconds by remember { mutableIntStateOf(0) }
    var seekOverlayTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(seekOverlayTrigger) {
        if (seekOverlayTrigger > 0 && seekOverlayDirection != null) {
            delay(750)
            seekOverlayDirection = null
            seekOverlaySeconds = 0
        }
    }

    // Overlays
    var showEpisodesDrawer by remember { mutableStateOf(false) }
    var showSubtitleDrawer by remember { mutableStateOf(false) }
    // Temporary: what the automatic Arabic subtitle picker actually saw, shown at
    // the top of the subtitle menu so one screenshot answers it.
    var subtitleDiag by remember { mutableStateOf<String?>(null) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    // Streams that already failed this session, so a dead host is not retried.
    var failedStreamUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var akoRetries by remember { mutableStateOf(0) }
    var akoRetryRequest by remember { mutableStateOf(0) }
    // Every url that came out of AKO's own stream list. An AKO link is signed and
    // expires, so its 404 means "ask again", not "the file is gone".
    var akoStreamUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    // ani-api (Animeify / Anime Slayer / HiAnime): a close title match asks
    // once and is remembered; an expired link re-resolves once, like AKO.
    var aniAmbiguous by remember {
        mutableStateOf<Pair<String, List<com.aria.stream.data.remote.aniapi.AniApiSource.Candidate>>?>(null)
    }
    var aniForced by remember { mutableStateOf<Pair<String, String>?>(null) }
    var aniRetries by remember { mutableStateOf(0) }
    var aniRetryRequest by remember { mutableStateOf(0) }
    var aniTitles by remember { mutableStateOf<List<String>>(emptyList()) }
    // Short trail of what the player did for this stream, attached to a failure
    // report so the issue carries the steps without a reproduction.
    val playbackSteps = remember { mutableStateListOf<String>() }

    // Opened automatically when this title has no MovieBox match or no links.
    var showOverrideSheet by remember { mutableStateOf(false) }
    var overrideSheetMessage by remember { mutableStateOf<String?>(null) }
    var overrideOriginalTitle by remember { mutableStateOf("") }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    // The preview only appears once the finger rests on a position, so frames do
    // not flash while the bar is being dragged.
    var sliderSettled by remember { mutableStateOf(false) }
    LaunchedEffect(isDraggingSlider, dragPosition) {
        if (!isDraggingSlider) {
            sliderSettled = false
            return@LaunchedEffect
        }
        sliderSettled = false
        delay(350)
        sliderSettled = true
    }

    // Subtitle Custom Variables
    var subtitleYOffset by remember { mutableFloatStateOf(prefs.getFloat("sub_y", 0f)) }
    var subtitleSize by remember { mutableFloatStateOf(prefs.getFloat("sub_size", 16f)) }
    // Weight is a global look setting like size and position: set once, kept.
    var subtitleWeight by remember {
        mutableIntStateOf(prefs.getInt("sub_weight", com.aria.stream.ui.components.player.SubtitleStyleLimits.DEFAULT_WEIGHT))
    }
    var parsedSubtitles by remember { mutableStateOf<List<SubtitleLine>>(emptyList()) }
    var activeSubtitleText by remember { mutableStateOf("") }
    var isDownloadingSub by remember { mutableStateOf(false) }
    
    // Subtitle sources page
    var subtitlePage by remember { mutableIntStateOf(0) }
    
    // Folder navigation state for in-drawer file browser (page 6)
    var folderNavStack by remember { mutableStateOf<List<Uri>>(emptyList()) }

    // Active media tracking (allows switching episodes without leaving screen)
    var activeId by remember { mutableStateOf(mediaId) }
    var activeTitle by remember { mutableStateOf(title) }
    var activeLocalFilePath by remember { mutableStateOf(localFilePath) }
    var loadedMediaId by remember { mutableStateOf<String?>(null) }
    val latestActiveId by rememberUpdatedState(activeId)
    val latestActiveTitle by rememberUpdatedState(activeTitle)
    val latestLoadedMediaId by rememberUpdatedState(loadedMediaId)

    // Offset/hidden are per-media UI state: restored for this episode and
    // persisted so they survive player restarts and episode switches.
    var subtitleTimeOffsetMs by remember(activeId) {
        mutableLongStateOf(prefs.getLong("sub_offset_$activeId", 0L))
    }
    var isSubtitleHidden by remember(activeId) {
        mutableStateOf(prefs.getBoolean("sub_hidden_$activeId", false))
    }
    LaunchedEffect(activeId, subtitleTimeOffsetMs) {
        prefs.edit().putLong("sub_offset_$activeId", subtitleTimeOffsetMs).apply()
    }
    LaunchedEffect(activeId, isSubtitleHidden) {
        prefs.edit().putBoolean("sub_hidden_$activeId", isSubtitleHidden).apply()
    }

    val downloadsList by viewModel.downloads.collectAsState(initial = emptyList())
    val subtitleDownloads by viewModel.subtitleDownloads.collectAsState(initial = emptyList())
    // Local file used for hash/FPS/release matching in the subtitle sources.
    val resolvedLocalVideoPath = remember(activeId, activeLocalFilePath, downloadsList) {
        activeLocalFilePath.ifBlank {
            downloadsList.find { it.id == activeId && it.status == "completed" }?.localFilePath.orEmpty()
        }
    }
    val activeTvInfo = remember(activeId) { SubtitleHelper.parseTvMediaId(activeId) }
    val parentTmdbId = activeTvInfo?.parentId ?: activeId
    val seriesEpisodes = remember(downloadsList, parentTmdbId) {
        downloadsList.filter { it.mediaId == parentTmdbId && it.status == "completed" }
    }

    val isTv = activeTvInfo != null
    val currentSeason = activeTvInfo?.season ?: 1
    val currentEpisode = activeTvInfo?.episode ?: 1

    // Room-first subtitle resolver. Explicit selection wins, then the newest
    // matching row, then legacy files in the canonical/standalone dirs.
    suspend fun resolveActiveSubtitleFile(): File? {
        val tmdbKey = parentTmdbId.takeIf { it.toLongOrNull() != null } ?: ""
        val row = try {
            viewModel.resolvePlayableSubtitle(activeId, tmdbKey, currentSeason, currentEpisode)
        } catch (_: Exception) {
            null
        }
        if (row != null) {
            val rowFile = File(row.localFilePath)
            if (rowFile.exists() && rowFile.length() > 0L) {
                return SubtitleDownloader.copyToCanonicalPlayerPath(context, rowFile, activeId) ?: rowFile
            }
            // The file was removed outside the app; drop the stale row.
            viewModel.deleteSubtitleDownload(row.id)
        }

        val downloadsDir = File(context.filesDir, "downloads")
        for (ext in SUBTITLE_EXTENSIONS) {
            val direct = File(downloadsDir, "$activeId$ext")
            if (direct.exists() && direct.length() > 0L) return direct
        }
        val standaloneDir = File(context.filesDir, "standalone_subtitles")
        return standaloneDir.listFiles()?.firstOrNull { candidate ->
            candidate.isFile && candidate.length() > 0L &&
                candidate.name.startsWith(activeId) &&
                SUBTITLE_EXTENSIONS.any { candidate.name.lowercase().endsWith(it) }
        }
    }

    var selectedSeason by remember(activeId) {
        mutableIntStateOf(currentSeason)
    }

    val seasonDetailsMap by viewModel.seasonDetails.collectAsState()
    LaunchedEffect(parentTmdbId, selectedSeason) {
        val tmdbIdInt = parentTmdbId.toIntOrNull()
        if (isTv && tmdbIdInt != null && selectedSeason > 0) {
            viewModel.fetchSeasonDetails(tmdbIdInt, selectedSeason)
        }
    }

    val tmdbKey = "$parentTmdbId-$selectedSeason"
    val tmdbSeasonState = seasonDetailsMap[tmdbKey]

    // Filler flags are numbered across the whole series, so the player needs the
    // earlier seasons' episode counts to place them on this season's rows.
    val tvDetailsMap by viewModel.tvDetails.collectAsState()
    var fillerByAbsolute by remember(parentTmdbId) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(parentTmdbId, isTv) {
        if (isTv) parentTmdbId.toIntOrNull()?.let { id -> viewModel.fetchTvDetails(id) }
    }
    LaunchedEffect(parentTmdbId, isTv, activeTitle) {
        if (isTv) {
            val id = parentTmdbId.toIntOrNull() ?: 0
            // A blank or placeholder title would be remembered as "this show has no
            // filler" for the id, so it is only asked once there is a real title.
            val title = activeTitle.substringBefore(" - ").trim()
            if (id > 0 && title.length >= 3) {
                fillerByAbsolute = viewModel.fillerFor(id, title)
            }
        }
    }
    // Specials (season 0) are not part of the filler list's numbering, and counting
    // them shifted every tag by four episodes on Bleach.
    val episodesBeforeSeason = remember(selectedSeason, tvDetailsMap, parentTmdbId) {
        val state = tvDetailsMap[parentTmdbId.toIntOrNull() ?: 0]
        val seasons = (state as? RequestState.Success)?.data?.seasons
        if (seasons == null) 0 else fillerEpisodesBefore(seasons, selectedSeason)
    }

    // One listing of the downloads folder, so building the episode list costs no
    // disk call per episode. Rebuilt only when the downloads themselves change.
    val subtitleFilesOnDisk: Set<String> = remember(seriesEpisodes, subtitleDownloads) {
        context.filesDir.resolve("downloads").listFiles()
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()
    }

    val episodesList: List<PlayerEpisodeItem> = remember(
        isTv, parentTmdbId, selectedSeason, tmdbSeasonState, seriesEpisodes, subtitleDownloads,
        subtitleFilesOnDisk
    ) {
        if (!isTv) emptyList()
        else if (tmdbSeasonState is RequestState.Success && !tmdbSeasonState.data.episodes.isNullOrEmpty()) {
            val eps = tmdbSeasonState.data.episodes ?: emptyList()
            eps.map { ep ->
                val epNum = ep.episodeNumber ?: 1
                val epId = "$parentTmdbId-s$selectedSeason-e$epNum"
                val dl = seriesEpisodes.find { it.id == epId }
                val hasSub = subtitleDownloads.any { it.mediaId == epId } ||
                    SUBTITLE_EXTENSIONS.any { "${epId}$it" in subtitleFilesOnDisk }
                PlayerEpisodeItem(
                    id = epId,
                    season = selectedSeason,
                    episode = epNum,
                    title = ep.name?.takeIf { it.isNotBlank() } ?: "الحلقة $epNum",
                    overview = ep.overview ?: "",
                    stillPath = ep.stillPath,
                    localFilePath = dl?.localFilePath ?: "",
                    streamUrl = "",
                    isDownloaded = dl != null,
                    hasSubtitle = hasSub
                )
            }
        } else if (seriesEpisodes.isNotEmpty()) {
            seriesEpisodes
                .filter { it.season == selectedSeason || selectedSeason == 0 }
                .sortedBy { it.episode }
                .map { dl ->
                    val hasSub = subtitleDownloads.any { it.mediaId == dl.id } ||
                        SUBTITLE_EXTENSIONS.any { "${dl.id}$it" in subtitleFilesOnDisk }
                    PlayerEpisodeItem(
                        id = dl.id,
                        season = dl.season,
                        episode = dl.episode,
                        title = dl.title,
                        localFilePath = dl.localFilePath,
                        streamUrl = "",
                        isDownloaded = true,
                        hasSubtitle = hasSub
                    )
                }
        } else {
            emptyList()
        }
    }

    // The episode he opened decides where the list starts: the window opens on the
    // batch that holds it, so episode 300 of a long season costs one batch instead
    // of every episode before it. Older batches load upwards, newer ones downwards.
    // The portrait tab and the landscape drawer share this one window.
    val currentEpisodeIdxInList = remember(episodesList, activeId, currentSeason, currentEpisode) {
        episodesList.indexOfFirst {
            it.id == activeId || (it.season == currentSeason && it.episode == currentEpisode)
        }
    }
    val episodeWindow = remember(selectedSeason, currentEpisodeIdxInList, episodesList.isNotEmpty()) {
        EpisodeWindow(seedIndex = currentEpisodeIdxInList, total = episodesList.size)
    }
    val windowStart = episodeWindow.start.coerceAtMost(episodesList.size)
    val windowEnd = episodeWindow.end.coerceAtMost(episodesList.size)
    val visibleEpisodes = remember(episodesList, windowStart, windowEnd) {
        if (windowEnd > windowStart) episodesList.subList(windowStart, windowEnd) else emptyList()
    }
    val currentEpisodeIdxInSlice =
        if (currentEpisodeIdxInList in windowStart until windowEnd) {
            currentEpisodeIdxInList - windowStart
        } else {
            -1
        }

    // Log WATCHED activity once when the player screen is entered
    LaunchedEffect(Unit) {
        if (title.isNotBlank()) {
            viewModel.logActivity("WATCHED", title)
        }
    }

    // Selected subtitle row for this episode (Room is the source of truth)
    val activeSubtitleRow = remember(subtitleDownloads, activeId, parentTmdbId, currentSeason, currentEpisode) {
        subtitleDownloads.firstOrNull {
            it.isSelected && (
                it.mediaId == activeId ||
                    (it.tmdbId == parentTmdbId && it.season == currentSeason && it.episode == currentEpisode)
                )
        } ?: subtitleDownloads.firstOrNull { it.mediaId == activeId }
    }

    // Subtitle status info text
    val subtitleStatusText = remember(parsedSubtitles, activeId, activeSubtitleRow, subtitleDownloads) {
        val episodeExists = activeSubtitleRow?.let { File(it.localFilePath).exists() } == true ||
            SUBTITLE_EXTENSIONS.any { File(context.filesDir, "downloads/$activeId$it").exists() }

        // Check if full series subtitle folder exists
        val baseIdOnly = parentTmdbId
        val seriesSubCount = File(context.filesDir, "downloads").listFiles()
            ?.count { file ->
                file.name.startsWith(baseIdOnly) &&
                    SUBTITLE_EXTENSIONS.any { ext -> file.name.lowercase().endsWith(ext) }
            } ?: 0

        buildString {
            if (parsedSubtitles.isNotEmpty() && episodeExists) {
                append("✓ ترجمة هذه الحلقة محملة")
                if (seriesSubCount > 1) {
                    append(" (+$seriesSubCount ترجمات للمسلسل)")
                }
            } else if (seriesSubCount > 0) {
                append("✓ تم تحميل $seriesSubCount ترجمة للمسلسل (ليس لهذه الحلقة)")
            } else {
                append("لم يتم تحميل ترجمة بعد")
            }
        }
    }

    // Compact "where did this subtitle come from" line for the status row
    val subtitleSourceText = remember(subtitleProvenance, parsedSubtitles) {
        if (parsedSubtitles.isEmpty()) null else subtitleProvenance?.displayLine() ?: "المصدر غير معروف"
    }

    // Update active subtitle
    LaunchedEffect(currentPosition, subtitleTimeOffsetMs, parsedSubtitles) {
        // Positive offset means "تأخير": show each line later in the video.
        val effectiveTime = currentPosition - subtitleTimeOffsetMs
        val currentSub = parsedSubtitles.find { effectiveTime in it.startTime..it.endTime }
        activeSubtitleText = currentSub?.text ?: ""
    }

    // Save subtitle position & size when changed
    LaunchedEffect(subtitleYOffset) {
        prefs.edit().putFloat("sub_y", subtitleYOffset).apply()
    }
    LaunchedEffect(subtitleWeight) {
        prefs.edit().putInt("sub_weight", subtitleWeight).apply()
    }
    LaunchedEffect(subtitleSize) {
        prefs.edit().putFloat("sub_size", subtitleSize).apply()
    }

    // Auto-hide controls
    LaunchedEffect(showControls, isPlaying, showEpisodesDrawer, showSubtitleDrawer, isDraggingSlider, landscapeQualityMenuExpanded) {
        if (showControls && isPlaying && !showEpisodesDrawer && !showSubtitleDrawer && !isDraggingSlider && !landscapeQualityMenuExpanded) {
            delay(4000)
            showControls = false
        }
    }

    // The system status bar follows the controls overlay. Re-applied on every popup
    // (quality menu, drawers) so a menu can never leave the bar stuck on screen.
    LaunchedEffect(isPortrait, showControls, showEpisodesDrawer, showSubtitleDrawer, landscapeQualityMenuExpanded, isSpeedUp) {
        val act = activity ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(act.window, act.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val chromeWanted = isPortrait || showControls || showEpisodesDrawer || showSubtitleDrawer || landscapeQualityMenuExpanded
        val navWanted = chromeWanted || isSpeedUp
        if (navWanted) {
            controller.show(WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        }
        // The long-press speed gesture must not pull the status bar back down.
        if (chromeWanted) {
            controller.show(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    // Immersive sticky status bar: a transient reveal, a dialog or a toast can
    // bring it back; while the chrome is not wanted it is put away again.
    LaunchedEffect(isPortrait, showControls, showEpisodesDrawer, showSubtitleDrawer, landscapeQualityMenuExpanded) {
        val act = activity ?: return@LaunchedEffect
        val chromeWanted = isPortrait || showControls || showEpisodesDrawer || showSubtitleDrawer || landscapeQualityMenuExpanded
        if (chromeWanted) return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(act.window, act.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        while (true) {
            delay(1500)
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    var isStreamLoading by remember { mutableStateOf(false) }
    var streamResolutionText by remember { mutableStateOf("") }
    var availableVideoFiles by remember { mutableStateOf<List<VideoFile>>(emptyList()) }
    var selectedVideoFile by remember { mutableStateOf<VideoFile?>(null) }
    // Which source the streams on screen came from: the download button and the
    // subtitle policy both depend on it.
    var streamOrigin by remember { mutableStateOf("") }
    // The same download sheet the episode rows open, so the player offers the
    // same quality choices instead of inventing a shortcut of its own.
    val movieBoxViewModel: com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel =
        androidx.lifecycle.viewmodel.compose.viewModel(
            factory = com.aria.stream.ui.viewmodel.ViewModelFactory(
                context.applicationContext as android.app.Application
            )
        )
    var showDownloadSheet by remember { mutableStateOf(false) }
    // The source choice belongs to the app, not to one episode: it is read from
    // SourcePreference and written back whenever it changes, so it survives a
    // restart. "auto" is Stremio first, then MovieBox.
    var sourceOverride by remember {
        mutableStateOf(com.aria.stream.data.SourcePreference.get(context))
    }


    // Setup ExoPlayer
    val exoPlayer = remember {
        val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
        val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context, extractorsFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            // Time-to-first-frame matters more than a deep buffer here: start on the
            // first segment that arrives and fill the rest in behind playback.
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        15_000, // min buffer
                        60_000, // max buffer
                        500,    // buffer needed to start
                        1_000   // buffer needed after a rebuffer
                    )
                    .build()
            )
            .build()
            .apply {
                playWhenReady = true
            }
    }


    // Wall clock of the tap that started this stream, for the watch log's
    // time-to-first-frame number. Nothing is shown on screen.
    var playRequestedAt by remember { mutableStateOf(0L) }

    fun playStreamFile(videoFile: VideoFile, seekPos: Long = -1L) {
        playbackError = null
        playbackSteps.clear()
        playbackSteps.add("tap ${videoFile.resolution}p ${videoFile.streamType}")
        playRequestedAt = System.currentTimeMillis()
        selectedVideoFile = videoFile
        streamResolutionText = "${videoFile.resolution}p"
        val resolvedUrl = videoFile.url
        val resolvedHeaders = videoFile.headers

        // A source that asks for its own User-Agent keeps it: the CDN answers 403
        // to anything else, and that includes the AES key request.
        val sourceUa = resolvedHeaders?.entries
            ?.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
        val httpDataSourceFactory = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(sourceUa ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .setAllowCrossProtocolRedirects(true)
            // Arabic hosts answer slower than MovieBox but still answer: give the
            // connection room, and fail with a visible error instead of hanging.
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        resolvedHeaders?.let { headers ->
            httpDataSourceFactory.setDefaultRequestProperties(headers)
        }
        val dataSourceFactory = androidx.media3.datasource.DefaultDataSource.Factory(context, httpDataSourceFactory)

        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(resolvedUrl))
        val isMpd = resolvedUrl.contains(".mpd") || resolvedUrl.contains("/dash/")
        if (isMpd) {
            mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
        }

        val mediaSource = if (resolvedUrl.contains(".m3u8")) {
            androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItemBuilder.build())
        } else if (isMpd) {
            androidx.media3.exoplayer.dash.DashMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItemBuilder.build())
        } else {
            androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItemBuilder.build())
        }

        exoPlayer.setMediaSource(mediaSource)
        playbackSteps.add("prepare")
        exoPlayer.seekTo(if (seekPos >= 0L) seekPos else 0L)
        exoPlayer.prepare()
        loadedMediaId = activeId
        exoPlayer.play()
    }

    // One fresh AKO lookup after a 403 or 404: the link expired, the new one is valid.
    LaunchedEffect(akoRetryRequest) {
        if (akoRetryRequest == 0) return@LaunchedEffect
        val failedSeason = selectedVideoFile?.season ?: 0
        val failedEpisode = selectedVideoFile?.episode ?: 0
        val tmdbId = parentTmdbId.toIntOrNull() ?: return@LaunchedEffect
        val freshId = if (failedSeason > 0) "tmdb:$tmdbId:$failedSeason:$failedEpisode"
        else "tmdb:$tmdbId"
        val freshType = if (failedSeason > 0) "series" else "movie"
        val fresh = withTimeoutOrNull(35_000) {
            runCatching {
                com.aria.stream.data.remote.stremio.StremioSources
                    .resolve(
                        freshType,
                        freshId,
                        com.aria.stream.data.remote.stremio.StremioSources.SLOW,
                        title = activeTitle
                    ).getOrNull()
            }.getOrNull()
        }
        val failedUrl = selectedVideoFile?.url.orEmpty()
        val failedHost = mediaHost(failedUrl)
        val freshFiles = fresh?.streams.orEmpty().map { stream ->
            com.aria.stream.data.remote.stremio.StremioAddon.toVideoFile(
                stream = stream,
                season = failedSeason,
                episode = failedEpisode
            )
        }
        if (freshFiles.isNotEmpty()) {
            akoStreamUrls = akoStreamUrls + freshFiles.map { it.url }
        }
        // The expired link is replaced, and a host that already refused this phone
        // is left alone while another one in the same answer is available.
        val freshFile = freshFiles.firstOrNull { mediaHost(it.url) != failedHost }
            ?: freshFiles.firstOrNull { it.url != failedUrl }
        if (freshFile != null) {
            playStreamFile(freshFile, seekPos = 0L)
        }
    }

    // One fresh ani-api lookup after a 403/404: Mediafire and Slayer links
    // expire, and a fresh resolve is the fix before falling to another source.
    LaunchedEffect(aniRetryRequest) {
        if (aniRetryRequest == 0) return@LaunchedEffect
        val provider = streamOrigin
        if (provider !in listOf("animeify", "anime_slayer", "hianime")) return@LaunchedEffect
        val failedSeason = selectedVideoFile?.season ?: 0
        val failedEpisode = selectedVideoFile?.episode ?: 0
        val outcome = withTimeoutOrNull(60_000) {
            runCatching {
                com.aria.stream.data.remote.aniapi.AniApiSource.resolve(
                    context = context,
                    provider = provider,
                    tmdbId = parentTmdbId.toIntOrNull(),
                    titles = aniTitles.ifEmpty { listOf(activeTitle) },
                    season = failedSeason,
                    episode = failedEpisode,
                    isTv = failedSeason > 0
                )
            }.getOrNull()
        }
        val freshFiles = (outcome as? com.aria.stream.data.remote.aniapi.AniApiSource.Outcome.Files)
            ?.files.orEmpty()
        val failedUrl = selectedVideoFile?.url.orEmpty()
        val freshFile = freshFiles.firstOrNull { it.url != failedUrl } ?: freshFiles.firstOrNull()
        if (freshFile != null) {
            availableVideoFiles = freshFiles
            playStreamFile(freshFile, seekPos = exoPlayer.currentPosition)
        }
    }

    fun persistCurrentProgress() {
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        // The duration is stored beside the position: a DASH download is an
        // .mpd plus chunks, and nothing can read its length off the file, which
        // is why the progress bar on the downloaded rows stopped appearing.
        val duration = exoPlayer.duration
        prefs.edit().putLong("pos_$activeId", position).apply()
        if (duration > 0L) prefs.edit().putLong("dur_$activeId", duration).apply()
        viewModel.updatePlaybackProgress(
            mediaId = activeId,
            playbackTitle = activeTitle,
            positionMs = position,
            durationMs = exoPlayer.duration
        )
    }

    fun switchEpisode(newId: String, newTitle: String, newLocalPath: String) {
        if (newId == activeId) return

        val outgoingPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (loadedMediaId == activeId) {
            persistCurrentProgress()
        }

        // Older builds could copy the outgoing position into the newly selected
        // episode's key while its stream link was still loading. Drop that copied
        // value so the selected episode resumes from its own progress (or 0).
        val targetPosition = prefs.getLong("pos_$newId", 0L)
        if (outgoingPosition > 0L &&
            targetPosition > 0L &&
            abs(targetPosition - outgoingPosition) <= 2_000L
        ) {
            prefs.edit().remove("pos_$newId").apply()
        }

        activeId = newId
        activeTitle = newTitle
        activeLocalFilePath = newLocalPath
        availableVideoFiles = emptyList()
        selectedVideoFile = null
    }

    // --- Pause on app background via lifecycle ---
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (exoPlayer.isPlaying) exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Attach ExoPlayer listener to track buffering / loading state
    DisposableEffect(exoPlayer) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = (playbackState == androidx.media3.common.Player.STATE_BUFFERING)
                if (playbackState == androidx.media3.common.Player.STATE_READY &&
                    playRequestedAt > 0L
                ) {
                    val ttff = System.currentTimeMillis() - playRequestedAt
                    playRequestedAt = 0L
                    val file = selectedVideoFile ?: return
                    val sourceName = when (streamOrigin) {
                        "stremio" -> file.sizeString.ifBlank { "Stremio" }
                        "moviebox" -> "MovieBox"
                        else -> streamOrigin.ifBlank { "غير معروف" }
                    }
                    val quality = if (file.resolution > 0) "${file.resolution}p" else "غير معروفة"
                    com.aria.stream.data.local.WatchStatsStore(
                        com.aria.stream.utils.AriaPrefs.get(context)
                    ).notePlayback(sourceName, quality, ttff)
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            // A dead host has to say so, with the source that owns the line, instead
            // of leaving the viewer on a spinner.
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val failedFile = selectedVideoFile
                // The addon's own name can be its config URL, so the site is taken
                // from the stream's host, never from the addon.
                val failedHost = failedFile?.url?.let { mediaHost(it) }.orEmpty()
                val source = failedHost.ifBlank {
                    streamOrigin.ifBlank { "المصدر" }
                }
                val cause = error.cause
                val status = (cause as? androidx.media3.datasource.HttpDataSource
                    .InvalidResponseCodeException)?.responseCode
                // One line, the site and the reason. No theory, no comforting.
                val reason = when {
                    status == 403 -> "الموقع رفض الطلب (403)"
                    status != null -> "الموقع رد بخطأ HTTP $status"
                    error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT ->
                        "مفيش رد في الوقت المحدد"
                    cause is java.net.UnknownHostException -> "الهوست مش بيتفتح"
                    error.errorCode == androidx.media3.common.PlaybackException
                        .ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "تعذر الاتصال بالهوست"
                    else -> error.errorCodeName
                }
                // One bad line is not the end: try the next candidate of the same
                // source before saying anything on screen. Another host first: the
                // hosts behave differently, and one that refuses this phone says
                // nothing about the one next to it in the same list.
                val unused = availableVideoFiles.filter {
                    it.url != failedFile?.url && it.url !in failedStreamUrls
                }
                val otherHost = failedFile?.let { failed ->
                    val failedHostName = mediaHost(failed.url)
                    unused.firstOrNull { mediaHost(it.url) != failedHostName }
                }
                val next = unused.firstOrNull()
                if (failedFile != null) {
                    failedStreamUrls = failedStreamUrls + failedFile.url
                    // The host is in the trail on every failure, so a report says
                    // which one refused instead of just "the source failed".
                    playbackSteps.add("fail $source http=${status ?: "-"}")
                    com.aria.stream.data.local.WatchStatsStore(
                        com.aria.stream.utils.AriaPrefs.get(context)
                    ).notePlaybackFailure(failedFile.url, source, reason)
                }
                // The detail goes to the issue route the downloads already use;
                // the screen only says which site failed and why.
                com.aria.stream.utils.CrashReporter.nonFatal(
                    IllegalStateException(
                        "playback failed: $reason (host=$source code=${error.errorCode})"
                    ),
                    "playback failure | url=${failedFile?.url.orEmpty()} | host=$source | " +
                        "source=${streamOrigin.ifBlank { "-" }} | http=${status ?: "-"} | " +
                        "quality=${failedFile?.resolution ?: 0}p | " +
                        "steps=${playbackSteps.joinToString(" > ")}"
                )
                // A different host from the list already in hand costs no request,
                // so it is taken before asking the addon again. ani-api files
                // are already in preference order (720, 1080, 480 last) and
                // their hosts differ per quality, so a host jump there is
                // exactly the walk down to the broken 480p: skip it.
                val aniOriginNow = streamOrigin in
                    listOf("animeify", "anime_slayer", "hianime")
                if (otherHost != null && !aniOriginNow) {
                    playbackSteps.add("host switch ${mediaHost(otherHost.url)}")
                    playStreamFile(otherHost, seekPos = exoPlayer.currentPosition)
                    return
                }
                // A signed AKO link expires at s+e, and an expired link answers 404
                // as often as 403: both mean fetch the list again, never that the
                // file is missing. The retry itself needs a coroutine, so the
                // listener only raises the request.
                val fromAko = failedFile?.url?.let { it in akoStreamUrls } == true
                if (streamOrigin == "stremio" && akoRetries < 1 &&
                    (status == 403 || (status == 404 && fromAko))
                ) {
                    akoRetries++
                    playbackSteps.add("$status -> fresh ako lookup")
                    akoRetryRequest++
                    return
                }
                if (next != null && aniOriginNow) {
                    // Next in preference order, never a quality walk-down.
                    playStreamFile(next, seekPos = exoPlayer.currentPosition)
                    return
                }
                // Every ani-api file failed (expired/IP-bound links answer
                // 403, 404, an HTML repair page the parser rejects, or a
                // dead connection): one fresh resolve before giving up.
                if (aniOriginNow && aniRetries < 1) {
                    aniRetries++
                    playbackSteps.add("ani failure -> fresh ani-api lookup")
                    aniRetryRequest++
                    return
                }
                if (next != null) {
                    playStreamFile(next, seekPos = exoPlayer.currentPosition)
                    return
                }
                playbackError = "تعذر التشغيل من $source: $reason"
                Toast.makeText(context, playbackError, Toast.LENGTH_LONG).show()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    // Load Media (Offline file or Online stream)
    LaunchedEffect(activeId, activeLocalFilePath, sourceOverride, aniForced) {
        var pathToPlay = activeLocalFilePath

        // Drop the outgoing media immediately. Without this, its position can be
        // reported as the new episode's progress while the stream link resolves.
        loadedMediaId = null
        currentPosition = 0L
        totalDuration = 0L
        exoPlayer.stop()
        exoPlayer.clearMediaItems()

        // Auto-detect completed local download if activeLocalFilePath was empty
        if (pathToPlay.isEmpty()) {
            val localDl = downloadsList.find { it.id == activeId && it.status == "completed" }
            if (localDl != null && File(localDl.localFilePath).exists()) {
                pathToPlay = localDl.localFilePath
            }
        }

        if (pathToPlay.isNotEmpty()) {
            // Local file playback
            val isContentUri = pathToPlay.startsWith("content://")
            val file = if (isContentUri) null else File(pathToPlay)
            if (isContentUri || (file != null && file.exists())) {
                val mediaItemBuilder = if (isContentUri) {
                    MediaItem.Builder().setUri(Uri.parse(pathToPlay))
                } else {
                    MediaItem.Builder().setUri(Uri.fromFile(file!!))
                }
                if (pathToPlay.endsWith(".mpd") || pathToPlay.contains("/dash/")) {
                    mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
                }

                val resolvedSubtitle = resolveActiveSubtitleFile()
                parsedSubtitles = if (resolvedSubtitle != null) {
                    SubtitleParser.parseBlock(resolvedSubtitle)
                } else {
                    emptyList()
                }
                subtitleProvenance = if (resolvedSubtitle != null) {
                    activeSubtitleRow?.let { row ->
                        SubtitleProvenance(
                            source = row.source.ifBlank { "ترجمة محمّلة" },
                            name = row.fileName.ifBlank { row.releaseName },
                            automatic = true
                        )
                    } ?: SubtitleProvenance(source = "ملف محمّل", name = resolvedSubtitle.name, automatic = true)
                } else {
                    null
                }

                exoPlayer.setMediaItem(mediaItemBuilder.build())
                val lastPos = prefs.getLong("pos_$activeId", 0L)
                exoPlayer.seekTo(if (lastPos > 0L) lastPos else 0L)
                exoPlayer.prepare()
                loadedMediaId = activeId
                exoPlayer.play()

                // Auto-download Arabic subtitle if not already present
                if (parsedSubtitles.isEmpty()) {
                    launch(Dispatchers.IO) {
                        val tmdbIdStr = parentTmdbId
                        val seasonSub = if (isTv) currentSeason else 0
                        val episodeSub = if (isTv) currentEpisode else 0
                        // The player's own duration is what tells a subtitle cut for
                        // this version from one timed for another.
                        val knownDuration = exoPlayer.duration.takeIf { it > 0L }
                            ?: totalDuration.takeIf { it > 0L }
                            ?: 0L
                        val subFile = SubtitleSources.fetchAndSaveArabicSubtitle(
                            context, tmdbIdStr, isTv, seasonSub, episodeSub,
                            activeTitle, activeId, knownDuration,
                            onDiagnostics = { line -> subtitleDiag = line }
                        )
                        if (subFile != null) {
                            parsedSubtitles = SubtitleParser.parseBlock(subFile)
                            subtitleProvenance = SubtitleProvenance(
                                source = "MovieBox",
                                name = subFile.name,
                                automatic = true
                            )
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "✓ تم تحميل الترجمة العربية", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
        } else {
            // Online Stream playback
            isStreamLoading = true
            try {
                val startSeason = if (isTv) currentSeason else 0
                val startEpisode = if (isTv) currentEpisode else 0
                val isTmdb = parentTmdbId.length < 10 && parentTmdbId.toLongOrNull() != null

                // A manual MovieBox match wins over the automatic name search.
                val manualMatch = if (isTmdb) viewModel.movieBoxOverrideFor(parentTmdbId) else null
                val mbSeason = if (isTv) (manualMatch?.seasonOverride ?: startSeason) else 0
                val mbEpisode = if (isTv) (startEpisode + (manualMatch?.episodeOffset ?: 0)) else 0

                // Order comes from SourcePreference: "auto" is Stremio first and
                // MovieBox second. The manual match sheet only opens when neither
                // source has the episode.
                val cleanQuery = activeTitle.split("-").first().trim()
                    .replace("\\s*\\([^)]*\\)\\s*".toRegex(), "")
                val searchTypeFallback = if (isTv) "series" else "movie"

                var videoList: List<com.aria.stream.data.remote.moviebox.models.VideoFile> =
                    emptyList()
                // Kept outside the block: the subtitle step below asks MovieBox for
                // subtitles by this id when the chosen stream carries none.
                var movieBoxSubjectId: String? = null
                // Why Stremio had nothing, shown with the rest of the reasons.
                var stremioNote: String? = null

                var stremioWhy: String? = null

                // ani-api Arabic anime sources lead Auto for anime only:
                // Animeify, then Anime Slayer, then HiAnime. An explicit pick
                // queries that provider alone, like ST/AKO/NUV. Non-anime
                // titles keep the old chain untouched.
                var aniNote: String? = null
                val aniProviders = when (sourceOverride) {
                    "animeify", "anime_slayer", "hianime" -> listOf(sourceOverride)
                    "auto" -> listOf("animeify", "anime_slayer", "hianime")
                    else -> emptyList()
                }
                if (aniProviders.isNotEmpty()) {
                    val tmdbInt = parentTmdbId.toIntOrNull()
                    if (tmdbInt != null) {
                        if (isTv) viewModel.fetchTvDetails(tmdbInt)
                        else viewModel.fetchMovieDetails(tmdbInt)
                    }
                    // Details are usually already cached from the detail
                    // screen; give them a short moment before deciding.
                    var waitedMs = 0
                    fun tvData() = tmdbInt?.let {
                        (viewModel.tvDetails.value[it] as? RequestState.Success)?.data
                    }
                    fun movieData() = tmdbInt?.let {
                        (viewModel.movieDetails.value[it] as? RequestState.Success)?.data
                    }
                    while (tmdbInt != null && waitedMs < 3_000 &&
                        (if (isTv) tvData() == null else movieData() == null)
                    ) {
                        delay(250)
                        waitedMs += 250
                    }
                    val genres = if (isTv) tvData()?.genres else movieData()?.genres
                    val originalLanguage =
                        if (isTv) tvData()?.originalLanguage else movieData()?.originalLanguage
                    val originCountry =
                        if (isTv) tvData()?.originCountry else movieData()?.originCountry
                    val detailsKnown = genres != null
                    val isAnime = detailsKnown &&
                        genres.orEmpty().any { it.id == 16 } &&
                        (originalLanguage == "ja" || originCountry.orEmpty().contains("JP"))
                    // An explicit pick is the user saying "this is anime";
                    // Auto only spends requests on a confirmed anime title.
                    if (isAnime || (sourceOverride != "auto" && !detailsKnown) ||
                        (sourceOverride != "auto" && isAnime)
                    ) {
                        val titles = listOfNotNull(
                            if (isTv) tvData()?.originalName else movieData()?.originalTitle,
                            if (isTv) tvData()?.name else movieData()?.title,
                            cleanQuery
                        ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
                        aniTitles = titles
                        val seasonEpisodeCount = if (isTv) {
                            tvData()?.seasons
                                ?.firstOrNull { it.seasonNumber == mbSeason }?.episodeCount
                        } else null
                        for (provider in aniProviders) {
                            if (videoList.isNotEmpty()) break
                            val outcome = withTimeoutOrNull(70_000) {
                                runCatching {
                                    com.aria.stream.data.remote.aniapi.AniApiSource.resolve(
                                        context = context,
                                        provider = provider,
                                        tmdbId = tmdbInt,
                                        titles = titles,
                                        season = if (isTv) mbSeason else 0,
                                        episode = if (isTv) mbEpisode else 0,
                                        isTv = isTv,
                                        episodeCount = seasonEpisodeCount,
                                        forcedAnimeId = aniForced
                                            ?.takeIf { it.first == provider }?.second
                                    )
                                }.getOrNull()
                            }
                            when (outcome) {
                                is com.aria.stream.data.remote.aniapi.AniApiSource.Outcome.Files -> {
                                    streamOrigin = provider
                                    videoList = outcome.files
                                }
                                is com.aria.stream.data.remote.aniapi.AniApiSource.Outcome.Ambiguous -> {
                                    // Ask once; fallback playback continues
                                    // meanwhile, and the pick re-resolves.
                                    aniAmbiguous = provider to outcome.candidates
                                    aniNote = "${com.aria.stream.data.remote.aniapi.AniApiSource.displayName(provider)}: اختار النتيجة الصحيحة"
                                }
                                is com.aria.stream.data.remote.aniapi.AniApiSource.Outcome.Failed ->
                                    aniNote = outcome.reason
                                null -> aniNote =
                                    "${com.aria.stream.data.remote.aniapi.AniApiSource.displayName(provider)}: مفيش رد"
                            }
                        }
                    } else if (sourceOverride != "auto") {
                        aniNote = "المصدر ده للأنمي بس"
                    }
                }

                // Stremio addons lead in Auto: the id comes straight from TMDB, so
                // there is no title matching and no episode numbering to get wrong,
                // and one GET returns every candidate stream. The other two sources
                // stay exactly as they are behind it.
                if (videoList.isEmpty() &&
                    (sourceOverride == "auto" || sourceOverride == "stremio")
                ) {
                    val stremioTmdbId = parentTmdbId.toIntOrNull()
                    if (stremioTmdbId == null) {
                        stremioNote = "Stremio: مفيش معرّف TMDB للعنصر ده"
                    }
                    if (stremioTmdbId != null) {
                        val sourced = withTimeoutOrNull(15_000) {
                            runCatching {
                                if (isTv) com.aria.stream.data.remote.stremio.StremioSources
                                    .resolve(
                                        "series",
                                        "tmdb:$stremioTmdbId:$mbSeason:$mbEpisode",
                                        com.aria.stream.data.remote.stremio.StremioSources.FAST,
                                        title = cleanQuery
                                    ).getOrNull()
                                else com.aria.stream.data.remote.stremio.StremioSources
                                    .resolve(
                                        "movie",
                                        "tmdb:$stremioTmdbId",
                                        com.aria.stream.data.remote.stremio.StremioSources.FAST,
                                        title = cleanQuery
                                    ).getOrNull()
                            }.onFailure { error ->
                                stremioWhy = (error as? com.aria.stream.data.remote.stremio.StremioAddon.Failure)
                                    ?.message
                                    ?: "Stremio: تعذر الاتصال بالإضافة"
                            }.getOrNull()
                        } ?: run {
                            if (stremioWhy == null) {
                                stremioWhy = "Stremio: مفيش رد في ١٥ ثانية"
                            }
                            null
                        }
                        if (sourced == null) {
                            stremioNote = stremioWhy ?: "Stremio: مفيش ستروات"
                        }
                        if (sourced != null && sourced.streams.isNotEmpty()) {
                            streamOrigin = "stremio"
                            // Subbed original first: dubbed streams are only offered
                            // when the addon has nothing else, and then they sit at the
                            // end of the quality row with their label.
                            val subbed = sourced.streams.filter { !it.isDub }
                            val offered = if (subbed.isNotEmpty()) subbed else sourced.streams
                            // The slow addon (AKO) is asked separately: whatever it
                            // returns is added to the list when it arrives, and a slow
                            // or empty answer can never delay what is playing now.
                            val slowId = if (isTv) {
                                "tmdb:$stremioTmdbId:$mbSeason:$mbEpisode"
                            } else {
                                "tmdb:$stremioTmdbId"
                            }
                            val slowType = if (isTv) "series" else "movie"
                            // Only Auto fans out. With ST or AKO chosen, that source
                            // and nothing else is queried.
                            if (sourceOverride == "auto") launch {
                                val slow = withTimeoutOrNull(35_000) {
                                    com.aria.stream.data.remote.stremio.StremioSources
                                        .resolve(
                                            slowType,
                                            slowId,
                                            com.aria.stream.data.remote.stremio.StremioSources.SLOW,
                                            title = cleanQuery
                                        ).getOrNull()
                                }
                                if (slow != null && slow.streams.isNotEmpty()) {
                                    val known = availableVideoFiles.map { it.url }.toSet()
                                    val extra = slow.streams
                                        .filter { it.url !in known && !it.isDub }
                                        .map { stream ->
                                            com.aria.stream.data.remote.stremio.StremioAddon
                                                .toVideoFile(
                                                    stream = stream,
                                                    season = if (isTv) mbSeason else 0,
                                                    episode = if (isTv) mbEpisode else 0
                                                )
                                        }
                                    if (extra.isNotEmpty()) {
                                        // These came from AKO: a 404 on one of them
                                        // is an expired link, not a missing file.
                                        akoStreamUrls = akoStreamUrls + extra.map { it.url }
                                        availableVideoFiles = (availableVideoFiles + extra)
                                            .distinctBy { it.url }
                                            .sortedByDescending { it.resolution }
                                    }
                                }
                            }
                            videoList = offered
                                .sortedBy { if (it.isDub) 1 else 0 }
                                .map { stream ->
                                val file = com.aria.stream.data.remote.stremio.StremioAddon
                                    .toVideoFile(
                                        stream = stream,
                                        season = if (isTv) mbSeason else 0,
                                        episode = if (isTv) mbEpisode else 0
                                    )
                                // Arabic audio needs no subtitles, so the flag rides
                                // along to the quality row as a label.
                                // The row says where the line came from, and flags a dub.
                                file.copy(
                                    sizeString = if (stream.isDub) "مدبلج" else stream.addonName
                                )
                            }
                        }
                    }
                }

                // NUV on its own: only Nuvio is queried, nothing else.
                if (sourceOverride == "nuvio" && videoList.isEmpty()) {
                    val nuvioTmdbId = parentTmdbId.toIntOrNull()
                    if (nuvioTmdbId != null) {
                        val nuvioId = if (isTv) "tmdb:$nuvioTmdbId:$mbSeason:$mbEpisode"
                        else "tmdb:$nuvioTmdbId"
                        val nuvioType = if (isTv) "series" else "movie"
                        val sourced = withTimeoutOrNull(30_000) {
                            runCatching {
                                com.aria.stream.data.remote.stremio.StremioSources
                                    .resolve(
                                        nuvioType,
                                        nuvioId,
                                        com.aria.stream.data.remote.stremio.StremioSources.NUVIO_ONLY,
                                        title = cleanQuery
                                    ).getOrNull()
                            }.getOrNull()
                        }
                        if (sourced != null && sourced.streams.isNotEmpty()) {
                            streamOrigin = "stremio"
                            videoList = sourced.streams
                                .filter { !it.isDub }
                                .ifEmpty { sourced.streams }
                                .map { stream ->
                                    val file = com.aria.stream.data.remote.stremio.StremioAddon
                                        .toVideoFile(
                                            stream = stream,
                                            season = if (isTv) mbSeason else 0,
                                            episode = if (isTv) mbEpisode else 0
                                        )
                                    file.copy(
                                        sizeString = if (stream.isDub) "مدبلج"
                                        else stream.addonName
                                    )
                                }
                        } else {
                            stremioNote = "Nuvio: مفيش ستروات"
                        }
                    }
                }

                // AKO on its own: a separate entry in the picker, asked alone and
                // given the time it needs because it is the slow one.
                if (sourceOverride == "ako" && videoList.isEmpty()) {
                    val akoTmdbId = parentTmdbId.toIntOrNull()
                    if (akoTmdbId == null) {
                        stremioNote = "AKO: مفيش معرّف TMDB للعنصر ده"
                    } else {
                        val akoId = if (isTv) "tmdb:$akoTmdbId:$mbSeason:$mbEpisode"
                        else "tmdb:$akoTmdbId"
                        val akoType = if (isTv) "series" else "movie"
                        val sourced = withTimeoutOrNull(35_000) {
                            runCatching {
                                com.aria.stream.data.remote.stremio.StremioSources
                                    .resolve(
                                        akoType,
                                        akoId,
                                        com.aria.stream.data.remote.stremio.StremioSources.SLOW,
                                        title = cleanQuery
                                    ).getOrNull()
                            }.getOrNull()
                        }
                        if (sourced != null && sourced.streams.isNotEmpty()) {
                            streamOrigin = "stremio"
                            val subbed = sourced.streams.filter { !it.isDub }
                            val offered = if (subbed.isNotEmpty()) subbed else sourced.streams
                            videoList = offered.map { stream ->
                                val file = com.aria.stream.data.remote.stremio.StremioAddon
                                    .toVideoFile(
                                        stream = stream,
                                        season = if (isTv) mbSeason else 0,
                                        episode = if (isTv) mbEpisode else 0
                                    )
                                file.copy(
                                    sizeString = if (stream.isDub) "مدبلج" else stream.addonName
                                )
                            }
                            akoStreamUrls = akoStreamUrls + videoList.map { it.url }
                        } else {
                            stremioNote = "AKO: مفيش رد في ٣٥ ثانية أو مفيش ستروات"
                        }
                    }
                }

                // Auto only: when the fast addons had nothing, give Nuvio and AKO
                // their own turn before the screen says there are no streams. Each
                // has its own cap, and a cap only ever ends that one source.
                if (videoList.isEmpty() && sourceOverride == "auto") {
                    val autoTmdbId = parentTmdbId.toIntOrNull()
                    if (autoTmdbId != null) {
                        val autoId = if (isTv) "tmdb:$autoTmdbId:$mbSeason:$mbEpisode"
                        else "tmdb:$autoTmdbId"
                        val autoType = if (isTv) "series" else "movie"
                        for (slow in listOf(
                            com.aria.stream.data.remote.stremio.StremioSources.NUVIO_ONLY,
                            com.aria.stream.data.remote.stremio.StremioSources.SLOW
                        )) {
                            if (videoList.isNotEmpty()) break
                            val sourced = withTimeoutOrNull(30_000) {
                                runCatching {
                                    com.aria.stream.data.remote.stremio.StremioSources
                                        .resolve(autoType, autoId, slow, title = cleanQuery)
                                        .getOrNull()
                                }.getOrNull()
                            }
                            if (sourced != null && sourced.streams.isNotEmpty()) {
                                streamOrigin = "stremio"
                                val files = sourced.streams
                                    .filter { !it.isDub }
                                    .ifEmpty { sourced.streams }
                                    .map { stream ->
                                        val file = com.aria.stream.data.remote.stremio.StremioAddon
                                            .toVideoFile(
                                                stream = stream,
                                                season = if (isTv) mbSeason else 0,
                                                episode = if (isTv) mbEpisode else 0
                                            )
                                        file.copy(
                                            sizeString = if (stream.isDub) "مدبلج"
                                            else stream.addonName
                                        )
                                    }
                                if (slow == com.aria.stream.data.remote.stremio
                                        .StremioSources.SLOW
                                ) {
                                    akoStreamUrls = akoStreamUrls + files.map { it.url }
                                }
                                videoList = files
                            }
                        }
                    }
                }

                // MovieBox second: a manual match still wins over the name search.
                if (videoList.isEmpty() && sourceOverride != "stremio" &&
                    sourceOverride != "ako" && sourceOverride != "nuvio" &&
                    sourceOverride !in listOf("animeify", "anime_slayer", "hianime")
                ) {
                    movieBoxSubjectId = if (isTmdb) {
                        manualMatch?.subjectId ?: run {
                            val searchRes = viewModel.movieBoxRepository.search(query = cleanQuery)
                            val results = searchRes.getOrNull() ?: emptyList()
                            (results.firstOrNull { it.type == searchTypeFallback } ?: results.firstOrNull())
                                ?.subjectId
                        }
                    } else {
                        parentTmdbId
                    }
                    videoList = movieBoxSubjectId?.let { id ->
                        viewModel.movieBoxRepository.getDownloadLinks(
                            subjectId = id,
                            season = if (isTv) mbSeason else null,
                            episode = if (isTv) mbEpisode else null
                        ).getOrNull().orEmpty()
                    }.orEmpty()
                }

                if (videoList.isNotEmpty() && streamOrigin.isEmpty()) streamOrigin = "moviebox"

                if (videoList.isEmpty()) {
                    overrideOriginalTitle = cleanQuery
                    overrideSheetMessage = buildString {
                        append("لم يتم العثور على العرض على سيرفرات البث.")
                        if (aniNote != null) {
                            append("\n")
                            append(aniNote)
                        }
                        if (stremioNote != null) {
                            append("\n")
                            append(stremioNote)
                        }
                        append("\nاختَر النتيجة الصحيحة من MovieBox.")
                    }
                    showOverrideSheet = true
                    throw Exception("لم يتم العثور على العرض على سيرفرات البث")
                }

                // A stream whose label says nothing is probed once (cached per url)
                // so a real 480p is not ranked as unknown.
                videoList = videoList.map { file ->
                    if (file.resolution > 0) return@map file
                    val real = withTimeoutOrNull(6_000) {
                        com.aria.stream.data.remote.stremio.StremioAddon.probeResolution(
                            file.url,
                            file.streamType == "hls",
                            file.headers ?: emptyMap()
                        )
                    } ?: 0
                    if (real > 0) file.copy(resolution = real) else file
                }
                // Highest first, and a stream with no usable label goes last instead
                // of pretending to be 0p. ani-api lists arrive in playback
                // preference order (720, 1080, 480 last) and keep it, so a
                // failure chain never walks down to the broken 480p.
                availableVideoFiles = if (streamOrigin in
                    listOf("animeify", "anime_slayer", "hianime")
                ) videoList else videoList.sortedByDescending { it.resolution }

                // Default to 480p as requested (fallback to lowest available or first)
                // 480p is the one he asks for, then 720p, then 1080p. A 4K entry is
                // never the automatic pick on a phone: it is a multi-gigabyte file.
                // ani-api qualities are not equal: Animeify's 480p link is
                // often dead and its 1080p is an HEVC mkv this phone may
                // not decode, while 720p is plain h264 mp4. Start there.
                val aniOrigin = streamOrigin in listOf("animeify", "anime_slayer")
                val chosenQuality = if (aniOrigin) {
                    videoList.firstOrNull { it.resolution == 720 }
                        ?: videoList.firstOrNull { it.resolution == 1080 }
                        ?: videoList.firstOrNull { it.resolution == 480 }
                } else {
                    videoList.firstOrNull { it.resolution == 480 }
                        ?: videoList.firstOrNull { it.resolution == 720 }
                        ?: videoList.firstOrNull { it.resolution == 1080 }
                }
                    ?: videoList.filter { it.resolution in 1..1440 }.maxByOrNull { it.resolution }
                    ?: videoList.firstOrNull()

                if (chosenQuality != null) {
                    val lastPos = prefs.getLong("pos_$activeId", 0L)
                    playStreamFile(chosenQuality, seekPos = if (lastPos > 0) lastPos else -1L)

                    // Auto-fetch Arabic subtitle for online stream
                    val hardsubOrigin = streamOrigin in listOf("animeify", "anime_slayer")
                    val resolvedStreamSubtitle =
                        if (hardsubOrigin) null else resolveActiveSubtitleFile()
                    parsedSubtitles = if (resolvedStreamSubtitle != null) {
                        SubtitleParser.parseBlock(resolvedStreamSubtitle)
                    } else {
                        emptyList()
                    }
                    subtitleProvenance = if (resolvedStreamSubtitle != null) {
                        activeSubtitleRow?.let { row ->
                            SubtitleProvenance(
                                source = row.source.ifBlank { "ترجمة محمّلة" },
                                name = row.fileName.ifBlank { row.releaseName },
                                automatic = true
                            )
                        } ?: SubtitleProvenance(source = "ملف محمّل", name = resolvedStreamSubtitle.name, automatic = true)
                    } else {
                        null
                    }

                    // Stremio streams often have Arabic burned into the picture, so an
                    // automatic external track would stack two subtitles on screen.
                    // The subtitle menu stays open for him; the automatic picker runs
                    // for MovieBox streams only.
                    if (parsedSubtitles.isEmpty() && streamOrigin == "moviebox") {
                        launch(Dispatchers.IO) {
                            var downloadedSubFile: File? = null
                            var registeredByHelper = false
                            if (chosenQuality.hasArabicSubtitle && chosenQuality.arabicSubtitleUrl != null) {
                                // The stream carries its own Arabic track: it wins over
                                // every external source and over the duration picker.
                                subtitleDiag = "ترجمة من الستريم نفسه"
                                downloadedSubFile = SubtitleDownloader.downloadAndExtractSubtitle(context, chosenQuality.arabicSubtitleUrl, activeId)
                            } else if (chosenQuality.allSubtitles.isNotEmpty()) {
                                val ar = chosenQuality.allSubtitles.find {
                                    it.languageCode.equals("ar", true) ||
                                        it.languageName.contains("Arabic", true) ||
                                        it.languageName.contains("عرب")
                                }
                                if (ar != null) {
                                    downloadedSubFile = SubtitleDownloader.downloadAndExtractSubtitle(context, ar.url, activeId)
                                }
                            } else if (chosenQuality.resourceId.isNotEmpty() && movieBoxSubjectId != null) {
                                val subRes = viewModel.movieBoxRepository.getSubtitles(movieBoxSubjectId, chosenQuality.resourceId).getOrNull()
                                if (subRes != null && subRes.hasArabic && subRes.arabicSubtitle != null) {
                                    downloadedSubFile = SubtitleDownloader.downloadAndExtractSubtitle(context, subRes.arabicSubtitle.url, activeId)
                                }
                            }

                            if (downloadedSubFile == null) {
                                val tmdbIdStr = parentTmdbId
                                downloadedSubFile = SubtitleSources.fetchAndSaveArabicSubtitle(
                                    context, tmdbIdStr, isTv, startSeason, startEpisode, activeTitle, activeId
                                )
                                registeredByHelper = downloadedSubFile != null
                            }

                            if (downloadedSubFile != null && downloadedSubFile.exists()) {
                                if (!registeredByHelper) {
                                    SubtitleDownloader.registerDownloadedSubtitle(
                                        context = context,
                                        file = downloadedSubFile,
                                        tmdbId = parentTmdbId,
                                        mediaId = activeId,
                                        title = activeTitle,
                                        mediaType = if (isTv) "tv" else "movie",
                                        season = startSeason,
                                        episode = startEpisode,
                                        language = "العربية",
                                        languageCode = "ar",
                                        source = "MovieBox",
                                        fileName = downloadedSubFile.name,
                                        releaseName = activeTitle,
                                        batchId = "auto_$activeId"
                                    )
                                }
                                parsedSubtitles = SubtitleParser.parseBlock(downloadedSubFile)
                                subtitleProvenance = SubtitleProvenance(
                                    source = "MovieBox",
                                    name = downloadedSubFile.name,
                                    automatic = true
                                )
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "✓ تم تحميل الترجمة العربية تلقائياً", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                } else {
                    // Only TMDB titles can be re-matched by hand.
                    if (isTmdb) {
                        overrideOriginalTitle = if (overrideOriginalTitle.isBlank()) {
                            activeTitle.split("-").first().trim()
                        } else {
                            overrideOriginalTitle
                        }
                        overrideSheetMessage = "لم يتم العثور على روابط تشغيل لهذا العمل على MovieBox. اختَر النتيجة الصحيحة."
                        showOverrideSheet = true
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "لم يتم العثور على روابط تشغيل", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                CrashReporter.nonFatal(context, e, "offline player")
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, userMessageFor(e, "تعذر تشغيل البث"), Toast.LENGTH_SHORT).show()
                }
            } finally {
                isStreamLoading = false
            }
        }
    }

    // The player reports play/pause, buffering and seeks itself, so the screen
    // no longer polls four states twenty times a second. A half-second ticker
    // moves the slider while something is playing, and saves the position every
    // five seconds of playback.
    DisposableEffect(exoPlayer, activeId) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = exoPlayer.duration
                if (dur > 0) totalDuration = dur
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                currentPosition = newPosition.positionMs
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    LaunchedEffect(activeId) {
        var lastReportedPosition = 0L
        while (true) {
            if (exoPlayer.isPlaying) {
                currentPosition = exoPlayer.currentPosition
                val dur = exoPlayer.duration
                if (dur > 0) totalDuration = dur
                if (currentPosition > 0 &&
                    loadedMediaId == activeId &&
                    kotlin.math.abs(currentPosition - lastReportedPosition) >= 5_000L
                ) {
                    lastReportedPosition = currentPosition
                    prefs.edit().putLong("pos_$activeId", currentPosition).apply()
                    viewModel.updatePlaybackProgress(
                        mediaId = activeId,
                        playbackTitle = activeTitle,
                        positionMs = currentPosition,
                        durationMs = totalDuration
                    )
                }
            }
            delay(500)
        }
    }

    // Sync playback speed
    LaunchedEffect(playbackSpeed) {
        exoPlayer.setPlaybackSpeed(playbackSpeed)
    }

    DisposableEffect(Unit) {
        onDispose {
            if (latestLoadedMediaId == latestActiveId) {
                val finalPosition = exoPlayer.currentPosition
                val finalDuration = exoPlayer.duration
                prefs.edit().putLong("pos_$latestActiveId", finalPosition).apply()
                if (finalDuration > 0L) prefs.edit().putLong("dur_$latestActiveId", finalDuration).apply()
                if (finalPosition > 0L && finalDuration > 0L) {
                    viewModel.updatePlaybackProgress(
                        mediaId = latestActiveId,
                        playbackTitle = latestActiveTitle,
                        positionMs = finalPosition,
                        durationMs = finalDuration
                    )
                }
            }
            exoPlayer.release()
        }
    }

    val currentSeekOverlayDir by rememberUpdatedState(seekOverlayDirection)

    val handleDoubleTapSeek: (Boolean) -> Unit = { isForward ->
        val dir = if (isForward) SeekDirection.FORWARD else SeekDirection.REWIND
        val targetPos = if (isForward) {
            (exoPlayer.currentPosition + 10000L).coerceAtMost(exoPlayer.duration)
        } else {
            (exoPlayer.currentPosition - 10000L).coerceAtLeast(0L)
        }
        exoPlayer.seekTo(targetPos)
        currentPosition = targetPos

        if (seekOverlayDirection == dir) {
            seekOverlaySeconds += 10
        } else {
            seekOverlayDirection = dir
            seekOverlaySeconds = 10
        }
        seekOverlayTrigger++
        showControls = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isPortrait) MaterialTheme.colorScheme.background else Color.Black)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isPortrait) Modifier.statusBarsPadding() else Modifier)
        ) {
            // Video surface container Box (16:9 in portrait, fillMaxSize in landscape)
            Box(
                modifier = if (isPortrait) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                } else {
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                }
            ) {
                // Video Surface
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            isClickable = false
                            isFocusable = false
                            subtitleView?.visibility = android.view.View.GONE
                            setOnTouchListener { _, _ -> false }
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (showDownloadSheet) {
                    com.aria.stream.ui.components.moviebox.MovieBoxDownloadSheet(
                        movieTitle = activeTitle.split(" - ").firstOrNull()?.trim() ?: activeTitle,
                        movieYear = null,
                        mediaType = if (activeTvInfo != null) "tv" else "movie",
                        seasonInfo = activeTvInfo?.season?.takeIf { it > 0 },
                        episodeInfo = activeTvInfo?.episode?.takeIf { it > 0 },
                        viewModel = movieBoxViewModel,
                        onDismissRequest = { showDownloadSheet = false },
                        onTryOtherMethod = { showDownloadSheet = false },
                        onDownloadClick = { url, quality, s, ep, still, headers ->
                            viewModel.requestDownload(
                                mediaId = activeId,
                                title = activeTitle,
                                posterPath = downloadsList.firstOrNull { it.id == activeId }?.posterPath ?: "",
                                stillPath = still,
                                mediaType = if (activeTvInfo != null) "tv" else "movie",
                                season = s,
                                episode = ep,
                                quality = quality,
                                customUrl = url,
                                customHeaders = headers
                            )
                            showDownloadSheet = false
                        },
                        alreadyDownloaded = { _, _, _ ->
                            downloadsList.any { it.id == activeId && it.status == "completed" }
                        }
                    )
                }

                // Custom Subtitle Overlay (directly overlaid on the video surface)
                if (!isSubtitleHidden && activeSubtitleText.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = if (isPortrait) 12.dp else 24.dp)
                            .offset(y = subtitleYOffset.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Text(
                            text = activeSubtitleText,
                            color = Color.White,
                            style = androidx.compose.ui.text.TextStyle(
                                // The same face the rest of the app uses, bundled in the APK.
                                fontFamily = com.aria.stream.ui.theme.IBMPlexSansArabicFontFamily,
                                fontSize = if (isPortrait) (subtitleSize * 0.82f).sp else subtitleSize.sp,
                                fontWeight = FontWeight(subtitleWeight.coerceIn(100, 900)),
                                lineHeight = if (isPortrait) (subtitleSize * 1.25f).sp else (subtitleSize * 1.5).sp,
                                textAlign = TextAlign.Center,
                                shadow = androidx.compose.ui.graphics.Shadow(
                                    color = Color.Black,
                                    offset = androidx.compose.ui.geometry.Offset(2f, 2f),
                                    blurRadius = 6f
                                )
                            ),
                            modifier = Modifier
                                .padding(bottom = if (isPortrait) 16.dp else 60.dp)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                // Skip intro / recap / credits from TheIntroDB. Draws nothing unless
                // a segment covers the playhead, and the lookup runs beside playback.
                SkipSegmentOverlay(
                    tmdbId = parentTmdbId.toIntOrNull() ?: 0,
                    isTv = isTv,
                    season = currentSeason,
                    episode = currentEpisode,
                    positionMs = currentPosition,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L),
                    viewModel = viewModel,
                    onSeekTo = { target ->
                        exoPlayer.seekTo(target)
                        currentPosition = target
                    },
                    bottomPadding = if (isPortrait) 84.dp else 96.dp,
                    endPadding = 14.dp
                )

                // YouTube-style Double Tap Seek Animation Overlay (shared for Portrait & Landscape)
                DoubleTapSeekOverlay(
                    direction = seekOverlayDirection,
                    seconds = seekOverlaySeconds,
                    triggerCount = seekOverlayTrigger,
                    isPortrait = isPortrait
                )

                if (isPortrait) {
                    // Portrait Gestures: tap toggles controls, double-tap seeks +/- 10s, continuous long-press speeds up 2x
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(playbackSpeed) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val pointerId = down.id
                                    val startX = down.position.x
                                    val startY = down.position.y
                                    val startNanos = System.nanoTime()
                                    var isLong = false

                                    val speedJob = scope.launch {
                                        delay(350)
                                        isLong = true
                                        exoPlayer.setPlaybackSpeed(2f)
                                        isSpeedUp = true
                                        showControls = false
                                    }

                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == pointerId }
                                        if (change == null || !change.pressed) {
                                            break
                                        }
                                        if (isLong) {
                                            change.consume()
                                        }
                                    }

                                    speedJob.cancel()

                                    if (isLong) {
                                        exoPlayer.setPlaybackSpeed(playbackSpeed)
                                        isSpeedUp = false
                                        showControls = false
                                    } else {
                                        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                                        val dist = kotlin.math.hypot(
                                            down.position.x - startX,
                                            down.position.y - startY
                                        )
                                        if (elapsedMs < 350L && dist < viewConfiguration.touchSlop) {
                                            val isRight = startX > size.width / 2f
                                            if (currentSeekOverlayDir != null) {
                                                val isMatchingSide = (isRight && currentSeekOverlayDir == SeekDirection.FORWARD) ||
                                                        (!isRight && currentSeekOverlayDir == SeekDirection.REWIND)
                                                if (isMatchingSide) {
                                                    handleDoubleTapSeek(isRight)
                                                    return@awaitEachGesture
                                                }
                                            }

                                            val secondDown = withTimeoutOrNull(250L) {
                                                awaitFirstDown(requireUnconsumed = false)
                                            }
                                            if (secondDown != null) {
                                                secondDown.consume()
                                                val secondRight = secondDown.position.x > size.width / 2f
                                                handleDoubleTapSeek(secondRight)
                                            } else {
                                                if (currentSeekOverlayDir == null) {
                                                    showControls = !showControls
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                    )

                    // Portrait In-Video Overlay (Back, Play/Pause/Spinner, Seekbar, Duration, Fullscreen expand)
                    PortraitPlayerVideoOverlay(
                        showControls = showControls,
                        isPlaying = isPlaying,
                        isLoading = isStreamLoading || isBuffering,
                        currentPosition = currentPosition,
                        totalDuration = totalDuration,
                        onPlayPause = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            isPlaying = exoPlayer.isPlaying
                        },
                        onSeek = { targetMs ->
                            exoPlayer.seekTo(targetMs)
                            currentPosition = targetMs
                        },
                        onBack = {
                            prefs.edit().putLong("pos_$activeId", exoPlayer.currentPosition).apply()
                            onBack()
                        },
                        onExpandToLandscape = {
                            isPortrait = false
                        },
                    )

                    // 2x Speed Badge (Portrait)
                    if (isSpeedUp) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = "2× Speed",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                } else {

        // Unified centered Volume/Brightness Overlay Pill
        // - Centered horizontally, positioned near the top of the video (top padding 32dp)
        // - Dark semi-transparent capsule with leading icon + horizontal level bar + percentage
        // - Visibility tied to showAdjustOverlay; auto-hide is driven by overlayHideTrigger (FIX 1)
        androidx.compose.animation.AnimatedVisibility(
            visible = showAdjustOverlay && adjustMode != null,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(250)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 32.dp)
        ) {
            val mode = adjustMode
            if (mode != null) {
                val fraction = when (mode) {
                    AdjustMode.VOLUME -> volumeFraction
                    AdjustMode.BRIGHTNESS -> currentBrightness
                }.coerceIn(0f, 1f)
                val icon = when (mode) {
                    AdjustMode.VOLUME -> when {
                        fraction <= 0f -> Icons.Default.VolumeOff
                        fraction < 0.5f -> Icons.Default.VolumeDown
                        else -> Icons.Default.VolumeUp
                    }
                    AdjustMode.BRIGHTNESS -> Icons.Default.WbSunny
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    // Horizontal rounded level bar — Box-based track + filled portion
                    Box(
                        modifier = Modifier
                            .width(140.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fraction)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    when (mode) {
                                        AdjustMode.VOLUME -> MaterialTheme.colorScheme.primary
                                        AdjustMode.BRIGHTNESS -> Color.White.copy(alpha = 0.9f)
                                    }
                                )
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "${(fraction * 100).roundToInt()}%",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Unified gesture handler: awaitEachGesture for tap, double-tap, long-press, volume/brightness drag
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)

                        // TASK 5 — Drawer guard: if either drawer is open, ignore this gesture entirely
                        if (showSubtitleDrawer || showEpisodesDrawer) {
                            down.consume()
                            return@awaitEachGesture
                        }

                        val startX = down.position.x
                        val startY = down.position.y
                        val startNanos = System.nanoTime()
                        val isRightSide = startX > size.width / 2f
                        val pointerId = down.id
                        val doubleTapTimeoutMs = 300L
                        val longPressMs = 400L

                        var gestureKind = "DOWN" // DOWN | LONG_PRESS | DRAG_VOLUME | DRAG_BRIGHTNESS
                        var lastY = startY
                        var volumeCommitNanos = 0L

                        // ─── Primary pointer tracking loop ──────────────────────────
                        while (true) {
                            // FIX 1: In DOWN state, race a 50ms timeout against awaitPointerEvent
                            // so long-press fires even with a completely motionless finger
                            val event = if (gestureKind == "DOWN") {
                                withTimeoutOrNull(50L) { awaitPointerEvent(PointerEventPass.Main) }
                            } else {
                                awaitPointerEvent(PointerEventPass.Main)
                            }

                            if (event == null) {
                                // Timeout occurred (only possible in DOWN state — motionless finger)
                                val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                                if (elapsedMs > longPressMs) {
                                    gestureKind = "LONG_PRESS"
                                    exoPlayer.setPlaybackSpeed(2f)
                                    isSpeedUp = true
                                    showControls = false
                                    wasLongPress = true
                                }
                                continue
                            }

                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || change.isConsumed) continue

                            val isUp = !change.pressed
                            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                            val dy = change.position.y - startY
                            val dx = change.position.x - startX
                            val totalDist = sqrt(dy * dy + dx * dx)
                            val touchSlop = viewConfiguration.touchSlop

                            when (gestureKind) {
                                "DOWN" -> {
                                    if (isUp) {
                                        gestureKind = "TAP1"
                                        break
                                    }

                                    // Long-press: finger stayed still for ~400ms
                                    if (elapsedMs > longPressMs && totalDist < touchSlop) {
                                        gestureKind = "LONG_PRESS"
                                        exoPlayer.setPlaybackSpeed(2f)
                                        isSpeedUp = true
                                        showControls = false
                                        wasLongPress = true
                                    }
                                    // Vertical drag: moved beyond slop, vertical dominates
                                    else if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                        gestureKind = if (isRightSide) "DRAG_VOLUME" else "DRAG_BRIGHTNESS"
                                        if (isRightSide) {
                                            adjustMode = AdjustMode.VOLUME
                                            showAdjustOverlay = true
                                            // FIX 2: resync volumeFraction from live AudioManager on drag entry
                                            volumeFraction = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
                                        } else {
                                            adjustMode = AdjustMode.BRIGHTNESS
                                            showAdjustOverlay = true
                                        }
                                        lastY = change.position.y
                                        change.consume()
                                    }
                                }

                                "LONG_PRESS" -> {
                                    if (isUp) {
                                        exoPlayer.setPlaybackSpeed(1f)
                                        isSpeedUp = false
                                        wasLongPress = false
                                        break
                                    }
                                    // All movement ignored while locked in long-press
                                }

                                "DRAG_VOLUME" -> {
                                    if (isUp) {
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume), 0)
                                        overlayHideTrigger++
                                        break
                                    }
                                    val dragDy = change.position.y - lastY
                                    if (abs(dragDy) > 0f) {
                                        lastY = change.position.y
                                        // FIX 2: continuous Float accumulator, no per-frame truncation
                                        volumeFraction = (volumeFraction - dragDy / size.height).coerceIn(0f, 1f)
                                        val newVol = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                        currentVolume = newVol

                                        // Throttle actual audioManager calls to ~80ms
                                        val now = System.nanoTime()
                                        if (now - volumeCommitNanos > 80_000_000) {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                            volumeCommitNanos = now
                                        }
                                        change.consume()
                                    }
                                }

                                "DRAG_BRIGHTNESS" -> {
                                    if (isUp) {
                                        overlayHideTrigger++
                                        break
                                    }
                                    val dragDy = change.position.y - lastY
                                    if (abs(dragDy) > 0f) {
                                        lastY = change.position.y
                                        val delta = -dragDy / size.height
                                        val newB = (currentBrightness + delta).coerceIn(0f, 1f)
                                        currentBrightness = newB
                                        activity?.window?.let { w ->
                                            w.attributes = w.attributes.apply { screenBrightness = newB }
                                        }
                                        change.consume()
                                    }
                                }
                            }
                        }

                        // ─── After first pointer up: first-tap candidate ───────────
                        if (gestureKind != "TAP1") return@awaitEachGesture

                        if (currentSeekOverlayDir != null) {
                            val isFirstTapRight = startX > size.width / 2f
                            val isMatchingSide = (isFirstTapRight && currentSeekOverlayDir == SeekDirection.FORWARD) ||
                                    (!isFirstTapRight && currentSeekOverlayDir == SeekDirection.REWIND)
                            if (isMatchingSide) {
                                handleDoubleTapSeek(isFirstTapRight)
                                return@awaitEachGesture
                            }
                        }

                        // Wait for a possible second tap within the double-tap window
                        val secondDown = withTimeoutOrNull(doubleTapTimeoutMs) {
                            awaitFirstDown(requireUnconsumed = true)
                        }

                        if (secondDown != null) {
                            // ── Second tap arrived — track it like the first ──
                            if (showSubtitleDrawer || showEpisodesDrawer) {
                                secondDown.consume()
                                return@awaitEachGesture
                            }

                            val secondId = secondDown.id
                            val secondStartX = secondDown.position.x
                            val secondStartY = secondDown.position.y
                            val secondStartNanos = System.nanoTime()
                            var secondKind = "DOWN"
                            var secondLastY = secondStartY
                            var secondVolumeCommitNanos = 0L

                            while (true) {
                                // FIX 1: same polling pattern for second-tap DOWN state
                                val secondEvent = if (secondKind == "DOWN") {
                                    withTimeoutOrNull(50L) { awaitPointerEvent(PointerEventPass.Main) }
                                } else {
                                    awaitPointerEvent(PointerEventPass.Main)
                                }

                                if (secondEvent == null) {
                                    val elapsed2 = (System.nanoTime() - secondStartNanos) / 1_000_000L
                                    if (elapsed2 > longPressMs) {
                                        secondKind = "LONG_PRESS"
                                        exoPlayer.setPlaybackSpeed(2f)
                                        isSpeedUp = true
                                        showControls = false
                                        wasLongPress = true
                                    }
                                    continue
                                }

                                val change = secondEvent.changes.firstOrNull { it.id == secondId }
                                if (change == null || change.isConsumed) continue

                                val isUp2 = !change.pressed
                                val elapsed2 = (System.nanoTime() - secondStartNanos) / 1_000_000L
                                val dy2 = change.position.y - secondStartY
                                val dx2 = change.position.x - secondStartX
                                val dist2 = sqrt(dy2 * dy2 + dx2 * dx2)
                                val ts = viewConfiguration.touchSlop

                                when (secondKind) {
                                    "DOWN" -> {
                                        if (isUp2) {
                                            // Clean second tap → fire double-tap seek
                                            val tapX = change.position.x
                                            val isSecondRight = tapX > size.width / 2f
                                            handleDoubleTapSeek(isSecondRight)
                                            break
                                        }

                                        if (elapsed2 > longPressMs && dist2 < ts) {
                                            secondKind = "LONG_PRESS"
                                            exoPlayer.setPlaybackSpeed(2f)
                                            isSpeedUp = true
                                            showControls = false
                                            wasLongPress = true
                                        } else if (abs(dy2) > ts && abs(dy2) > abs(dx2)) {
                                            val isSecondRight = secondStartX > size.width / 2f
                                            secondKind = if (isSecondRight) "DRAG_VOLUME" else "DRAG_BRIGHTNESS"
                                            if (isSecondRight) {
                                                adjustMode = AdjustMode.VOLUME
                                                showAdjustOverlay = true
                                                // FIX 2: resync volumeFraction on second-tap drag entry
                                                volumeFraction = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
                                            } else {
                                                adjustMode = AdjustMode.BRIGHTNESS
                                                showAdjustOverlay = true
                                            }
                                            secondLastY = change.position.y
                                            change.consume()
                                        }
                                    }

                                    "LONG_PRESS" -> {
                                        if (isUp2) {
                                            exoPlayer.setPlaybackSpeed(1f)
                                            isSpeedUp = false
                                            wasLongPress = false
                                            break
                                        }
                                    }

                                    "DRAG_VOLUME" -> {
                                        if (isUp2) {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume), 0)
                                            overlayHideTrigger++
                                            break
                                        }
                                        val dragDy2 = change.position.y - secondLastY
                                        if (abs(dragDy2) > 0f) {
                                            secondLastY = change.position.y
                                            // FIX 2: continuous Float accumulator
                                            volumeFraction = (volumeFraction - dragDy2 / size.height).coerceIn(0f, 1f)
                                            val newVol2 = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                            currentVolume = newVol2
                                            val now = System.nanoTime()
                                            if (now - secondVolumeCommitNanos > 80_000_000) {
                                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol2, 0)
                                                secondVolumeCommitNanos = now
                                            }
                                            change.consume()
                                        }
                                    }

                                    "DRAG_BRIGHTNESS" -> {
                                        if (isUp2) {
                                            overlayHideTrigger++
                                            break
                                        }
                                        val dragDy2 = change.position.y - secondLastY
                                        if (abs(dragDy2) > 0f) {
                                            secondLastY = change.position.y
                                            val delta = -dragDy2 / size.height
                                            val newB2 = (currentBrightness + delta).coerceIn(0f, 1f)
                                            currentBrightness = newB2
                                            activity?.window?.let { w ->
                                                w.attributes = w.attributes.apply { screenBrightness = newB2 }
                                            }
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        } else {
                            // ── Second tap timeout → single tap ──
                            if (currentSeekOverlayDir == null) {
                                showControls = !showControls
                            }
                        }
                    }
                }
        )

        // 2x Speed Badge
        if (isSpeedUp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 32.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    text = "2× Speed",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }



        // Custom UI Controls Overlay
        androidx.compose.animation.AnimatedVisibility(
            visible = showControls || showEpisodesDrawer || showSubtitleDrawer,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(300))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (showEpisodesDrawer || showSubtitleDrawer) Color.Black.copy(alpha = 0.5f) else Color.Transparent)
            ) {
                // Top Bar
                if (!isSpeedUp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // In landscape this returns to portrait; it never leaves the episode.
                            IconButton(onClick = { isPortrait = true }, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    imageVector = Icons.Default.ScreenRotation,
                                    contentDescription = "الوضع الرأسي",
                                    tint = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            if (isTv) {
                                val sNum = currentSeason
                                val eNum = currentEpisode
                                Text(
                                    text = activeTitle.substringBefore(" - "),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "S$sNum - E$eNum",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            } else {
                                Text(
                                    text = activeTitle,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Home button (exit to home screen, keep app alive)
                            IconButton(
                                onClick = {
                                    exoPlayer.pause()
                                    activity?.moveTaskToBack(true)
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.2f))
                            ) {
                                Icon(Icons.Default.Home, contentDescription = "الخروج إلى الشاشة الرئيسية", tint = Color.White)
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Active Downloads button
                            val activeDlCount = downloadsList.count { it.status == "downloading" || it.status == "queued" }
                            if (activeDlCount > 0) {
                                var showActiveDlSheet by remember { mutableStateOf(false) }
                                IconButton(
                                    onClick = { showActiveDlSheet = true },
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f))
                                ) {
                                    Icon(IosIcons.ArrowDownCircle, contentDescription = "التحميلات النشطة", tint = MaterialTheme.colorScheme.tertiary)
                                }

                                if (showActiveDlSheet) {
                                    ModalBottomSheet(
                                        onDismissRequest = { showActiveDlSheet = false },
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text("التحميلات النشطة", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(bottom = 16.dp))
                                            val activeDls = downloadsList.filter { it.status == "downloading" || it.status == "queued" || it.status == "paused" }
                                            LazyColumn(
                                                modifier = Modifier,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsByKey(activeDls, id = { it.id }) { dl ->
                                                    DownloadItemRow(item = dl, viewModel = viewModel, onPlayClick = {})
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                            }

                            // Subtitle Button
                            IconButton(
                                onClick = {
                                    showSubtitleDrawer = !showSubtitleDrawer
                                    showEpisodesDrawer = false
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (showSubtitleDrawer) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f))
                            ) {
                                Icon(IosIcons.ClosedCaptions, contentDescription = "ترجمة", tint = Color.White)
                            }

                            // Quality Selector in Landscape (for online streams)
                            if (availableVideoFiles.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(12.dp))
                                Box {
                                    IconButton(
                                        onClick = { landscapeQualityMenuExpanded = true },
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.2f))
                                    ) {
                                        Text(
                                            text = "${selectedVideoFile?.resolution ?: streamResolutionText.removeSuffix("p")}p",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = landscapeQualityMenuExpanded,
                                        onDismissRequest = { landscapeQualityMenuExpanded = false },
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    ) {
                                        availableVideoFiles.map { it.resolution }.distinct().sorted().forEach { q ->
                                            DropdownMenuItem(
                                                text = {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = "${q}p",
                                                            fontWeight = if (q == (selectedVideoFile?.resolution ?: 0)) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (q == (selectedVideoFile?.resolution ?: 0)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                        )
                                                        if (q == (selectedVideoFile?.resolution ?: 0)) {
                                                            Spacer(modifier = Modifier.width(8.dp))
                                                            Icon(
                                                                imageVector = Icons.Default.Check,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                        }
                                                    }
                                                },
                                                onClick = {
                                                    landscapeQualityMenuExpanded = false
                                                    val targetFile = availableVideoFiles.find { it.resolution == q }
                                                    if (targetFile != null && targetFile != selectedVideoFile) {
                                                        val currentPos = exoPlayer.currentPosition
                                                        playStreamFile(targetFile, seekPos = currentPos)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Episodes Button
                            if (isTv) {
                                IconButton(
                                    onClick = {
                                        showEpisodesDrawer = !showEpisodesDrawer
                                        showSubtitleDrawer = false
                                    },
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (showEpisodesDrawer) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f))
                                ) {
                                    Icon(Icons.Default.VideoLibrary, contentDescription = "الحلقات", tint = Color.White)
                                }
                            }
                        }
                    }
                }

                // Center Play/Pause & +- 10s
                if (!showEpisodesDrawer && !showSubtitleDrawer && !isSpeedUp) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(40.dp)
                    ) {
                        IconButton(
                            onClick = { handleDoubleTapSeek(false) },
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Replay10, "تأخير ١٠ ثوان", tint = Color.White, modifier = Modifier.size(40.dp))
                        }

                        if (isStreamLoading || isBuffering) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    isPlaying = exoPlayer.isPlaying
                                },
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "تشغيل / إيقاف",
                                    tint = Color.White,
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { handleDoubleTapSeek(true) },
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Forward10, "تقديم ١٠ ثوان", tint = Color.White, modifier = Modifier.size(40.dp))
                        }
                    }
                }

                // Bottom Progress Bar + Controls Row + Battery/Clock
                if (!showEpisodesDrawer && !showSubtitleDrawer && !isSpeedUp) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 40.dp, vertical = 24.dp)
                            .padding(bottom = 8.dp)
                    ) {
                        // Time indicators
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(formatTimeRange(currentPosition), color = Color.White, style = MaterialTheme.typography.labelMedium)
                            Text(formatTimeRange(totalDuration), color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                        // Custom thin seekbar. The touch area is the full 48dp a
                        // finger needs; the 3dp track is drawn on the box centre,
                        // so it stays exactly where it was.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        if (totalDuration > 0) {
                                            val percent = (offset.x / this.size.width).coerceIn(0f, 1f)
                                            exoPlayer.seekTo((percent * totalDuration).toLong())
                                        }
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            isDraggingSlider = true
                                            if (totalDuration > 0) {
                                                dragPosition = (offset.x / this.size.width).coerceIn(0f, 1f)
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            if (totalDuration > 0) {
                                                dragPosition = (change.position.x / this.size.width).coerceIn(0f, 1f)
                                            }
                                            change.consume()
                                        },
                                        onDragEnd = {
                                            isDraggingSlider = false
                                            if (totalDuration > 0) {
                                                val newPos = (dragPosition * totalDuration).toLong()
                                                exoPlayer.seekTo(newPos)
                                            }
                                        },
                                        onDragCancel = {
                                            isDraggingSlider = false
                                        }
                                    )
                                }
                        ) {
                            val progress = if (isDraggingSlider) dragPosition else if (totalDuration > 0) (currentPosition.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f) else 0f
                            val trackColor = MaterialTheme.colorScheme.primary
                            val inactiveColor = Color.White.copy(alpha = 0.3f)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val trackHeight = 3.dp.toPx()
                                val thumbRadius = 6.dp.toPx()
                                val centerY = size.height / 2
                                // Inactive track
                                drawRoundRect(
                                    color = inactiveColor,
                                    topLeft = androidx.compose.ui.geometry.Offset(0f, centerY - trackHeight / 2),
                                    size = androidx.compose.ui.geometry.Size(size.width, trackHeight),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2)
                                )
                                // Active track
                                val activeWidth = size.width * progress
                                if (activeWidth > 0f) {
                                    drawRoundRect(
                                        color = trackColor,
                                        topLeft = androidx.compose.ui.geometry.Offset(0f, centerY - trackHeight / 2),
                                        size = androidx.compose.ui.geometry.Size(activeWidth, trackHeight),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2)
                                    )
                                }
                                // Thumb dot
                                val thumbX = activeWidth.coerceAtMost(size.width - thumbRadius).coerceAtLeast(thumbRadius)
                                drawCircle(
                                    color = trackColor,
                                    radius = thumbRadius,
                                    center = androidx.compose.ui.geometry.Offset(thumbX, centerY)
                                )
                            }
                            // Frame preview while dragging (local files only)
                            if (isDraggingSlider && totalDuration > 0) {
                                val previewPos = (dragPosition * totalDuration).toLong()
                                Text(
                                    text = formatTimeRange(previewPos),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .offset(y = (-30).dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = 0.75f))
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Bottom row: controls (left) + battery & clock (right)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Left side: play/pause + next episode
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                // Play/Pause or buffering indicator
                                if (isStreamLoading || isBuffering) {
                                    Box(
                                        modifier = Modifier.size(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                            isPlaying = exoPlayer.isPlaying
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "تشغيل / إيقاف",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }

                                // Next episode (only for TV series). The TMDB episode
                                // list covers streaming too; downloads are the fallback.
                                if (isTv) {
                                    val episodePool: List<PlayerEpisodeItem> =
                                        if (episodesList.isNotEmpty()) {
                                            episodesList
                                        } else {
                                            seriesEpisodes.map { dl ->
                                                PlayerEpisodeItem(
                                                    id = dl.id,
                                                    season = dl.season,
                                                    episode = dl.episode,
                                                    title = dl.title,
                                                    localFilePath = dl.localFilePath,
                                                    isDownloaded = true
                                                )
                                            }
                                        }
                                    val nextEp = episodePool
                                        .filter { it.episode > currentEpisode && it.season == currentSeason }
                                        .minByOrNull { it.episode }
                                    if (nextEp != null) {
                                        IconButton(
                                            onClick = {
                                                val baseSeriesTitle = activeTitle.substringBefore(" - ")
                                                val newTitle = "$baseSeriesTitle - الموسم ${nextEp.season} الحلقة ${nextEp.episode}"
                                                switchEpisode(nextEp.id, newTitle, nextEp.localFilePath)
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.SkipNext,
                                                contentDescription = "الحلقة التالية",
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Right side: Switch to portrait mode icon button
                            IconButton(
                                onClick = {
                                    isPortrait = true
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.StayCurrentPortrait,
                                    contentDescription = "الوضع الرأسي",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    } // closes else branch of if (isPortrait)
} // closes video container Box

        // Below-video content for Portrait Mode
        if (isPortrait) {
            PortraitPlayerBottomContent(
                activeId = activeId,
                activeTitle = activeTitle,
                isTv = isTv,
                currentSeason = currentSeason,
                currentEpisode = currentEpisode,
                isStream = activeLocalFilePath.isEmpty(),
                streamResolution = streamResolutionText,
                episodes = visibleEpisodes,
                currentEpisodeIndex = currentEpisodeIdxInSlice,
                hasEarlierEpisodes = episodeWindow.hasEarlier(),
                hasLaterEpisodes = episodeWindow.hasLater(episodesList.size),
                remainingLaterEpisodes = episodeWindow.laterCount(episodesList.size),
                onLoadEarlierEpisodes = { episodeWindow.loadEarlier() },
                onLoadLaterEpisodes = { episodeWindow.loadLater(episodesList.size) },
                fillerByAbsolute = fillerByAbsolute,
                episodesBeforeSeason = episodesBeforeSeason,
                selectedSeason = selectedSeason,
                onSelectSeason = { s -> selectedSeason = s },
                onSelectEpisode = { epItem ->
                    val baseSeriesTitle = activeTitle.substringBefore(" - ")
                    val newTitle = if (epItem.title.contains("الحلقة")) {
                        "$baseSeriesTitle - ${epItem.title}"
                    } else {
                        "$baseSeriesTitle - الموسم ${epItem.season} الحلقة ${epItem.episode}"
                    }
                    switchEpisode(epItem.id, newTitle, epItem.localFilePath)
                },
                parsedSubtitles = parsedSubtitles,
                subtitleStatusText = subtitleStatusText,
                subtitleSourceText = subtitleSourceText,
                subtitleTimeOffsetMs = subtitleTimeOffsetMs,
                onSubtitleTimeOffsetChange = { offset -> subtitleTimeOffsetMs = offset },
                subtitleSize = subtitleSize,
                onSubtitleSizeChange = { sz -> subtitleSize = sz },
                subtitleYOffset = subtitleYOffset,
                onSubtitleYOffsetChange = { y -> subtitleYOffset = y },
                subtitleWeight = subtitleWeight,
                onSubtitleWeightChange = { w -> subtitleWeight = w },
                isSubtitleHidden = isSubtitleHidden,
                onToggleSubtitleHidden = { isSubtitleHidden = !isSubtitleHidden },
                onOpenSubtitleSourceSheet = {
                    showSubtitleDrawer = true
                },
                qualityLabels = availableVideoFiles.map { file ->
                    val base = if (file.resolution > 0) "${file.resolution}p" else "جودة غير محددة"
                    if (file.sizeString.isBlank()) base else "$base · ${file.sizeString}"
                },
                selectedQualityIndex = availableVideoFiles.indexOf(selectedVideoFile)
                    .takeIf { it >= 0 },
                onSelectQualityIndex = { index ->
                    val target = availableVideoFiles.getOrNull(index)
                    if (target != null && target != selectedVideoFile) {
                        playStreamFile(target, seekPos = exoPlayer.currentPosition)
                    }
                },
                availableQualities = availableVideoFiles.map { it.resolution }.distinct().sorted(),
                dubQualities = availableVideoFiles
                    .filter { it.sizeString == "مدبلج" }
                    .map { it.resolution }
                    .toSet(),
                selectedQuality = selectedVideoFile?.resolution ?: streamResolutionText.removeSuffix("p").toIntOrNull(),
                onSelectQuality = { res ->
                    val targetFile = availableVideoFiles.find { it.resolution == res }
                    if (targetFile != null && targetFile != selectedVideoFile) {
                        val currentPos = exoPlayer.currentPosition
                        playStreamFile(targetFile, seekPos = currentPos)
                    }
                },
                playbackSpeed = playbackSpeed,
                onCycleSpeed = {
                    playbackSpeed = when (playbackSpeed) {
                        1f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2f
                        2f -> 0.75f
                        else -> 1f
                    }
                    exoPlayer.setPlaybackSpeed(playbackSpeed)
                },
                // Same action as the download button on the episode row: take the
                // episode that is playing now. It is hidden once it is on the device,
                // and the download then shows up in the downloads list like any other.
                // Opens the very same sheet as the download button on an episode
                // row, quality choices included; hidden once the episode is here.
                sourceLabel = com.aria.stream.data.SourcePreference.label(sourceOverride),
                onSourceSelected = { picked ->
                    sourceOverride = picked
                    com.aria.stream.data.SourcePreference.set(context, picked)
                    availableVideoFiles = emptyList()
                    selectedVideoFile = null
                },
                // The sheet behind this button is MovieBox's, so it only exists for
                // streams that came from MovieBox.
                onDownloadClick = if (
                    streamOrigin != "moviebox" ||
                    downloadsList.any { it.id == activeId && it.status == "completed" } ||
                    selectedVideoFile?.streamType == "hls"
                ) {
                    null
                } else {
                    { showDownloadSheet = true }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    } // closes Column

    // ===== SUBTITLE DRAWER =====
                AnimatedVisibility(
                    visible = showSubtitleDrawer,
                    enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Box(Modifier.fillMaxSize()) {
                        // Scrim: tapping outside the Card closes the drawer
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    showSubtitleDrawer = false
                                }
                        )
                        Card(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(360.dp),
                            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                        ) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            // Dynamic header with back button
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (subtitlePage != 0) {
                                    IconButton(onClick = {
                                        if (subtitlePage == 6 && folderNavStack.size > 1) {
                                            // Pop one folder level in the file browser
                                            folderNavStack = folderNavStack.dropLast(1)
                                        } else {
                                            subtitlePage = 0
                                            folderNavStack = emptyList()
                                        }
                                    }) {
                                        Icon(IosIcons.ChevronRight, "رجوع")
                                    }
                                }
                                    Text(
                                        when (subtitlePage) {
                                            0 -> "الترجمة"
                                            1 -> "بحث MovieBox"
                                            2 -> "Subdl"
                                            3 -> "OpenSubtitles"
                                            4 -> "الترجمات المحملة"
                                            5 -> "إدارة الباتشات"
                                            6 -> "متصفح الملفات"
                                            else -> "الترجمة"
                                        },
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { showSubtitleDrawer = false }) {
                                    Icon(AppIcons.Close, "إغلاق")
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Animated page switching
                            AnimatedContent(
                                targetState = subtitlePage,
                                transitionSpec = {
                                    if (targetState > initialState) {
                                        (slideInHorizontally { it } + fadeIn(animationSpec = tween(350)))
                                            .togetherWith(slideOutHorizontally { -it / 3 } + fadeOut(animationSpec = tween(250)))
                                    } else {
                                        (slideInHorizontally { -it } + fadeIn(animationSpec = tween(350)))
                                            .togetherWith(slideOutHorizontally { it / 3 } + fadeOut(animationSpec = tween(250)))
                                    }
                                },
                                label = "sub_page",
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            ) { page ->
                                when (page) {
                                    // ===== PAGE 0: Main Controls (scrollable) =====
                                    0 -> {
                                        val mainScrollState = rememberScrollState()
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(mainScrollState)
                                        ) {
                                            // Subtitle status note
                                            Text(
                                                text = subtitleStatusText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(bottom = 2.dp)
                                            )
                                            if (!subtitleSourceText.isNullOrBlank()) {
                                                Text(
                                                    text = subtitleSourceText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(bottom = 8.dp)
                                                )
                                            }

                                            // Controls for offset (only when subtitles loaded)
                                            if (parsedSubtitles.isNotEmpty()) {
                                                Card(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                                ) {
                                                    Column(modifier = Modifier.padding(12.dp)) {
                                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                            Text(if (isSubtitleHidden) "الترجمة مخفية" else "إخفاء الترجمة", style = MaterialTheme.typography.bodyMedium)
                                                            IconButton(onClick = { isSubtitleHidden = !isSubtitleHidden }) {
                                                                Icon(if (isSubtitleHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        // Size, position and weight in one block, the same
                                                        // composable the portrait tab uses.
                                                        com.aria.stream.ui.components.player.SubtitleStyleControls(
                                                            sizeSp = subtitleSize,
                                                            yOffsetDp = subtitleYOffset,
                                                            weight = subtitleWeight,
                                                            onSizeChange = { sz -> subtitleSize = sz },
                                                            onYOffsetChange = { y -> subtitleYOffset = y },
                                                            onWeightChange = { w -> subtitleWeight = w },
                                                            textColor = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                            Text("تزامن الوقت", style = MaterialTheme.typography.bodyMedium)
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                IconButton(onClick = { subtitleTimeOffsetMs += 100L }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Add, "تأخير") }
                                                                Text("${subtitleTimeOffsetMs / 1000f}s", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(50.dp), textAlign = TextAlign.Center)
                                                                IconButton(onClick = { subtitleTimeOffsetMs -= 100L }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Remove, "تقديم") }
                                                            }
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(12.dp))
                                            }

                                            // Navigation buttons section
                                            val scope = rememberCoroutineScope()

                                            // Row: MovieBox search + Download series
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { subtitlePage = 1 },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(AppIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("بحث MovieBox", fontSize = 11.sp, maxLines = 1)
                                                }
                                                if (isTv) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            scope.launch {
                                                                isDownloadingSub = true
                                                                val allEpisodes = downloadsList.filter { it.mediaId == parentTmdbId && it.status == "completed" }
                                                                for (ep in allEpisodes) {
                                                                    try {
                                                                        val subs = SubtitleSources.fetchSubtitles(parentTmdbId, true, ep.season, ep.episode, activeTitle.substringBefore(" - "))
                                                                        val arSub = subs.firstOrNull { it.lang.contains("AR", ignoreCase = true) } ?: subs.firstOrNull()
                                                                        if (arSub != null) {
                                                                            val subFile = SubtitleDownloader.downloadAndExtractSubtitle(context, arSub.url, ep.id)
                                                                            if (subFile != null) {
                                                                                SubtitleDownloader.registerDownloadedSubtitle(
                                                                                    context = context,
                                                                                    file = subFile,
                                                                                    tmdbId = parentTmdbId,
                                                                                    mediaId = ep.id,
                                                                                    title = ep.title,
                                                                                    mediaType = "tv",
                                                                                    season = ep.season,
                                                                                    episode = ep.episode,
                                                                                    language = arSub.lang,
                                                                                    languageCode = arSub.langCode,
                                                                                    source = arSub.source,
                                                                                    fileName = arSub.name,
                                                                                    releaseName = arSub.releaseName,
                                                                                    fps = arSub.fps,
                                                                                    originalUrl = arSub.url,
                                                                                    batchId = "series_$activeId"
                                                                                )
                                                                            }
                                                                        }
                                                                    } catch (_: Exception) { }
                                                                }
                                                                isDownloadingSub = false
                                                            }
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                        enabled = !isDownloadingSub
                                                    ) {
                                                        if (isDownloadingSub) {
                                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                                                        } else {
                                                            Icon(IosIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                                            Spacer(modifier = Modifier.width(4.dp))
                                                            Text("تحميل المسلسل", fontSize = 11.sp, maxLines = 1)
                                                        }
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // Local file picker — opens in-drawer file explorer (page 6)
                                            OutlinedButton(
                                                onClick = { subtitlePage = 6 },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("اختيار ملف ترجمة من الجهاز", fontSize = 12.sp)
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // Divider with "مصادر إضافية" label
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(modifier = Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)))
                                                Text(
                                                    "مصادر إضافية",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                                    modifier = Modifier.padding(horizontal = 8.dp)
                                                )
                                                Box(modifier = Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)))
                                            }

                                            // Subdl button → page 2
                                            OutlinedButton(
                                                onClick = { subtitlePage = 2 },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(IosIcons.ClosedCaptions, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color(0xFF4A90D9))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Subdl", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A90D9))
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // OpenSubtitles button → page 3
                                            OutlinedButton(
                                                onClick = { subtitlePage = 3 },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(IosIcons.ClosedCaptions, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color(0xFF7CB342))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("OpenSubtitles", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7CB342))
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // ترجمات محملة button → page 4
                                            OutlinedButton(
                                                onClick = { subtitlePage = 4 },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.Default.LibraryBooks, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("الترجمات المحملة", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // إدارة الباتشات button → page 5
                                            OutlinedButton(
                                                onClick = { subtitlePage = 5 },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("إدارة الباتشات", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            }

                                            Spacer(modifier = Modifier.height(16.dp))
                                        }
                                    }

                                    // ===== PAGES 1, 2, 3: SubtitleSourceSheet (shared component) =====
                                    1, 2, 3 -> {
                                        val seasonNum = if (isTv) currentSeason else 0
                                        val episodeNum = if (isTv) currentEpisode else 0

                                        SubtitleSourceSheet(
                                            diagnostics = subtitleDiag,
                                            tmdbId = parentTmdbId,
                                            isTv = isTv,
                                            season = seasonNum,
                                            episode = episodeNum,
                                            titleFallback = activeTitle,
                                            initialPage = page,
                                            videoFilePath = resolvedLocalVideoPath,
                                            videoFileName = resolvedLocalVideoPath.substringAfterLast('/'),
                                            onNavigateBack = { subtitlePage = 0 },
                                            onSubtitleLoaded = { file, language, langCode, source, name, matchedEpisode, batchId ->
                                                parsedSubtitles = SubtitleParser.parseBlock(file)
                                                subtitleProvenance = SubtitleProvenance(
                                                    source = source.ifBlank { "ترجمة محمّلة" },
                                                    name = name.ifBlank { file.name },
                                                    automatic = false
                                                )
                                                viewModel.saveSubtitleDownload(
                                                    tmdbId = parentTmdbId,
                                                    title = activeTitle,
                                                    posterPath = "",
                                                    language = language,
                                                    languageCode = langCode,
                                                    source = source,
                                                    localFilePath = file.absolutePath,
                                                    mediaType = if (isTv) "tv" else "movie",
                                                    season = currentSeason,
                                                    episode = if (matchedEpisode > 0) matchedEpisode else currentEpisode,
                                                    fileName = name,
                                                    batchId = batchId,
                                                    mediaId = activeId,
                                                    releaseName = name,
                                                    format = SubtitleDownloader.detectSubtitleFormat(file),
                                                    isSelected = true
                                                )
                                                showSubtitleDrawer = false
                                            },
                                            customDownload = { downloadUrl, onError ->
                                                val file = SubtitleDownloader.downloadAndExtractSubtitle(context, downloadUrl, activeId, onError)
                                                if (file != null) listOf(Pair(file, 0)) else emptyList()
                                            }
                                        )
                                    }

                                    // ===== PAGE 4: Downloaded subtitle browser (selection mode) =====
                                    4 -> {
                                        // The same design as the subtitles screen: one card
                                        // per title, episodes inside it, a line between them.
                                        val allSubtitles by viewModel.subtitleDownloads.collectAsState(initial = emptyList())
                                        val works = remember(allSubtitles) { groupSubtitlesByWork(allSubtitles) }
                                        var expandedKey by remember { mutableStateOf<String?>(works.firstOrNull()?.key) }
                                        LazyColumn(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            contentPadding = PaddingValues(vertical = 4.dp)
                                        ) {
                                            if (works.isEmpty()) {
                                                item {
                                                    Box(
                                                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            "لا توجد ترجمات محملة",
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                                        )
                                                    }
                                                }
                                            }
                                            itemsByKey(works, id = { it.key }) { work ->
                                                SubtitleWorkCard(
                                                    work = work,
                                                    expanded = expandedKey == work.key,
                                                    onToggle = {
                                                        expandedKey = if (expandedKey == work.key) null else work.key
                                                    },
                                                    onDeleteWork = {
                                                        val deletesActive = work.items.any { it.id == activeSubtitleRow?.id }
                                                        work.items.forEach { viewModel.deleteSubtitleDownload(it.id) }
                                                        if (deletesActive) {
                                                            parsedSubtitles = emptyList()
                                                            activeSubtitleText = ""
                                                        }
                                                    },
                                                    onDeleteOne = { item ->
                                                        if (item.id == activeSubtitleRow?.id) {
                                                            parsedSubtitles = emptyList()
                                                            activeSubtitleText = ""
                                                        }
                                                        viewModel.deleteSubtitleDownload(item.id)
                                                    },
                                                    onSelect = { item ->
                                                        val file = File(item.localFilePath)
                                                        if (file.exists()) {
                                                            viewModel.selectSubtitleDownload(item.id)
                                                            parsedSubtitles = SubtitleParser.parseBlock(file)
                                                            subtitleProvenance = SubtitleProvenance(
                                                                source = item.source.ifBlank { "ترجمة محمّلة" },
                                                                name = file.name,
                                                                automatic = false
                                                            )
                                                            showSubtitleDrawer = false
                                                            subtitlePage = 0
                                                            Toast.makeText(context, "تم تفعيل الترجمة", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    activeFilePath = activeSubtitleRow?.localFilePath
                                                )
                                            }
                                        }
                                    }

                                    // ===== PAGE 5: Batch management overview =====
                                    5 -> {
                                        val batchGroups by viewModel.subtitleBatchGroups.collectAsState(initial = emptyList())
                                        val scrollState = rememberScrollState()
                                        Column(
                                            modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(4.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (batchGroups.isEmpty()) {
                                                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                                    Text("لا توجد باتشات", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                                                }
                                            } else {
                                                batchGroups.forEach { batch ->
                                                    SubtitleBatchCard(
                                                        batchGroup = batch,
                                                        expanded = false,
                                                        onToggle = { },
                                                        onDeleteAll = {
                                                            val deletesActive = batch.items.any { it.id == activeSubtitleRow?.id }
                                                            batch.items.forEach { viewModel.deleteSubtitleDownload(it.id) }
                                                            if (deletesActive) {
                                                                parsedSubtitles = emptyList()
                                                                activeSubtitleText = ""
                                                            }
                                                        },
                                                        onDeleteOne = { index ->
                                                            val item = batch.items[index]
                                                            if (item.id == activeSubtitleRow?.id) {
                                                                parsedSubtitles = emptyList()
                                                                activeSubtitleText = ""
                                                            }
                                                            viewModel.deleteSubtitleDownload(item.id)
                                                        },
                                                        onClickOne = { index ->
                                                            val item = batch.items[index]
                                                            val file = File(item.localFilePath)
                                                            if (file.exists()) {
                                                                viewModel.selectSubtitleDownload(item.id)
                                                                parsedSubtitles = SubtitleParser.parseBlock(file)
                                                                subtitleProvenance = SubtitleProvenance(
                                                                    source = "ترجمة محمّلة",
                                                                    name = file.name,
                                                                    automatic = false
                                                                )
                                                                showSubtitleDrawer = false
                                                                subtitlePage = 0
                                                            }
                                                        }
                                                    )
                                                }
                                                Spacer(Modifier.height(8.dp))
                                                Text(
                                                    text = "المجموع: ${batchGroups.sumOf { it.items.size }} ترجمة",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                                    modifier = Modifier.padding(horizontal = 8.dp)
                                                )
                                            }
                                        }
                                    }

                                    // ===== PAGE 6: In-drawer subtitle file browser (SAF-based) =====
                                    6 -> {
                                        val scope = rememberCoroutineScope()
                                        val treeUriString = remember {
                                            prefs.getString("subtitle_tree_uri", null)
                                        }
                                        var treeUri by remember { mutableStateOf(treeUriString?.let { Uri.parse(it) }) }

                                        // SAF tree-grant launcher (one-time setup)
                                        val treeLauncher = rememberLauncherForActivityResult(
                                            contract = ActivityResultContracts.OpenDocumentTree()
                                        ) { uri ->
                                            if (uri != null) {
                                                try {
                                                    val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                                    context.contentResolver.takePersistableUriPermission(uri, takeFlags)
                                                    prefs.edit().putString("subtitle_tree_uri", uri.toString()).apply()
                                                    treeUri = uri
                                                    folderNavStack = listOf(uri)
                                                } catch (_: Exception) { }
                                            }
                                        }

                                        // Launcher for back-up: pick any folder as an alternative
                                        val pickFolderLauncher = rememberLauncherForActivityResult(
                                            contract = ActivityResultContracts.OpenDocumentTree()
                                        ) { uri ->
                                            if (uri != null) {
                                                try {
                                                    val takeP = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                                    context.contentResolver.takePersistableUriPermission(uri, takeP)
                                                    prefs.edit().putString("subtitle_tree_uri", uri.toString()).apply()
                                                    treeUri = uri
                                                    folderNavStack = listOf(uri)
                                                } catch (_: Exception) { }
                                            }
                                        }

                                        if (treeUri == null) {
                                            // No tree granted yet — show grant prompt
                                            Column(
                                                modifier = Modifier.fillMaxSize().padding(16.dp),
                                                verticalArrangement = Arrangement.Center,
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Icon(
                                                    Icons.Default.Folder,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(48.dp),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(Modifier.height(12.dp))
                                                Text(
                                                    "للوصول إلى ملفات الترجمة على جهازك، يرجى منح الإذن بالوصول إلى المجلد الجذر",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    textAlign = TextAlign.Center
                                                )
                                                Spacer(Modifier.height(16.dp))
                                                OutlinedButton(
                                                    onClick = { treeLauncher.launch(null) },
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("منح الوصول إلى المجلد")
                                                }
                                            }
                                        } else {
                                            // Determine current DocumentFile from folderNavStack
                                            val currentFolderUri = folderNavStack.lastOrNull() ?: treeUri
                                            val currentFolder = remember(currentFolderUri) {
                                                currentFolderUri?.let { DocumentFile.fromTreeUri(context, it) }
                                            }

                                            if (currentFolder == null || !currentFolder.exists()) {
                                                Text(
                                                    "تعذر الوصول إلى المجلد. الرجاء منح الوصول مرة أخرى.",
                                                    modifier = Modifier.padding(16.dp),
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                Spacer(Modifier.height(8.dp))
                                                OutlinedButton(
                                                    onClick = { pickFolderLauncher.launch(null) },
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                                ) {
                                                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("إعادة منح الوصول")
                                                }
                                            } else {
                                                val entries = remember(currentFolderUri, folderNavStack) {
                                                    currentFolder.listFiles()
                                                        .filter { entry ->
                                                            entry.isDirectory ||
                                                                entry.name?.let { name ->
                                                                    val lower = name.lowercase()
                                                                    lower.endsWith(".srt") || lower.endsWith(".ass") || lower.endsWith(".ssa") || lower.endsWith(".vtt")
                                                                } == true
                                                        }
                                                        .sortedBy { entry ->
                                                            // Folders first (0), then files (1), sorted by name
                                                            val prefix = if (entry.isDirectory) "0_" else "1_"
                                                            prefix + (entry.name?.lowercase() ?: "")
                                                        }
                                                }

                                                LazyColumn(
                                                    modifier = Modifier.fillMaxSize(),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    itemsByKey(entries, id = { it.uri.toString() }) { entry ->
                                                        val isDir = entry.isDirectory()
                                                        val fileName = entry.name ?: "(بدون اسم)"
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .clickable(
                                                                    interactionSource = remember { MutableInteractionSource() },
                                                                    indication = null,
                                                                    onClick = {
                                                                        if (isDir) {
                                                                            folderNavStack = folderNavStack + entry.uri
                                                                        }
                                                                    }
                                                                )
                                                                .padding(12.dp),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Icon(
                                                                imageVector = if (isDir) Icons.Default.Folder else Icons.Default.Description,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(20.dp),
                                                                tint = if (isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                                            )
                                                            Spacer(Modifier.width(8.dp))
                                                            Text(
                                                                text = fileName,
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            if (!isDir) {
                                                                TextButton(
                                                                    onClick = {
                                                                        scope.launch {
                                                                            try {
                                                                                val originalName = entry.name ?: "subtitle.srt"
                                                                                val ext = originalName.substringAfterLast('.')
                                                                                val tempFile = File(context.cacheDir, "browser_sub.$ext")
                                                                                context.contentResolver.openInputStream(entry.uri)?.use { input ->
                                                                                    tempFile.outputStream().use { output -> input.copyTo(output) }
                                                                                }
                                                                                parsedSubtitles = SubtitleParser.parseBlock(tempFile)
                                                                                subtitleProvenance = SubtitleProvenance(
                                                                                    source = "من الجهاز",
                                                                                    name = originalName,
                                                                                    automatic = false
                                                                                )
                                                                                if (parsedSubtitles.isNotEmpty()) {
                                                                                    showSubtitleDrawer = false
                                                                                    subtitlePage = 0
                                                                                }
                                                                            } catch (_: Exception) { }
                                                                        }
                                                                    }
                                                                ) {
                                                                    Text("اختيار", fontSize = 11.sp)
                                                                }
                                                            }
                                                        }
                                                    }

                                                    // Empty state
                                                    if (entries.isEmpty()) {
                                                        item {
                                                            Box(
                                                                modifier = Modifier.fillMaxWidth().padding(32.dp),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Text(
                                                                    "لا توجد ملفات ترجمة (.srt/.ass/.vtt) في هذا المجلد",
                                                                    style = MaterialTheme.typography.bodyMedium,
                                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                                                    textAlign = TextAlign.Center
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }

                // ===== EPISODES DRAWER =====
                AnimatedVisibility(
                    visible = showEpisodesDrawer && !isPortrait,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Box(Modifier.fillMaxSize()) {
                        // Scrim: tapping outside the Card closes the drawer
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    showEpisodesDrawer = false
                                }
                        )
                        Card(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(340.dp)
                            .align(Alignment.TopEnd),
                        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                    ) {
                        // Same list and same source as the portrait episodes tab, so
                        // the drawer and that tab can never disagree. The season
                        // selection is the screen-level one the tab uses.
                        val availableSeasons = remember(episodesList) {
                            episodesList.map { it.season }.distinct().sorted()
                        }
                        val seasonEps = remember(visibleEpisodes, selectedSeason) {
                            visibleEpisodes.filter { it.season == selectedSeason }.sortedBy { it.episode }
                        }
                        val drawerEarlierRows = if (episodeWindow.hasEarlier()) 1 else 0
                        val drawerEpisodeIds = remember(seasonEps) { seasonEps.map { it.id } }
                        val episodesListState = rememberLazyListState()
                        val currentEpIndex = remember(seasonEps, activeId) {
                            seasonEps.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                        }

                        // Only when the drawer opens or the episode changes: a batch
                        // being added must not pull him back to the watched episode.
                        LaunchedEffect(showEpisodesDrawer, selectedSeason, currentEpIndex) {
                            if (showEpisodesDrawer && seasonEps.isNotEmpty()) {
                                delay(150)
                                episodesListState.animateScrollToItem(currentEpIndex + drawerEarlierRows)
                            }
                        }

                        val requestEarlierDrawer = rememberEpisodeWindowScroll(
                            state = episodesListState,
                            ids = drawerEpisodeIds,
                            hasEarlier = episodeWindow.hasEarlier(),
                            hasLater = episodeWindow.hasLater(episodesList.size),
                            topRows = drawerEarlierRows,
                            onLoadEarlier = { episodeWindow.loadEarlier() },
                            onLoadLater = { episodeWindow.loadLater(episodesList.size) }
                        )

                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("الحلقات", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                                IconButton(onClick = { showEpisodesDrawer = false }) {
                                    Icon(AppIcons.Close, "إغلاق")
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))

                            if (episodesList.isEmpty()) {
                                Text("لا توجد حلقات متاحة لهذا الموسم.", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                            } else {
                                // Season selector — navigate between seasons that have downloads
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    itemsByKey(availableSeasons, id = { it }) { sNo ->
                                        val selected = sNo == selectedSeason
                                        FilterChip(
                                            selected = selected,
                                            onClick = { selectedSeason = sNo },
                                            label = { Text("الموسم $sNo", fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                selectedLabelColor = Color.White,
                                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                labelColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))

                                LazyColumn(
                                    state = episodesListState,
                                    modifier = Modifier,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (episodeWindow.hasEarlier()) {
                                        item(key = EPISODE_EARLIER_KEY) {
                                            EpisodeEarlierRow(onClick = requestEarlierDrawer)
                                        }
                                    }
                                    itemsByKey(seasonEps, id = { it.id }) { ep ->
                                        val isPlayingThis = ep.id == activeId ||
                                            (ep.season == currentSeason && ep.episode == currentEpisode)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (isPlayingThis) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                                                .clickable {
                                                    val baseSeriesTitle = activeTitle.substringBefore(" - ")
                                                    val newTitle = if (ep.title.contains("الحلقة")) {
                                                        "$baseSeriesTitle - ${ep.title}"
                                                    } else {
                                                        "$baseSeriesTitle - الموسم ${ep.season} الحلقة ${ep.episode}"
                                                    }
                                                    switchEpisode(ep.id, newTitle, ep.localFilePath)
                                                    showEpisodesDrawer = false
                                                }
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isPlayingThis) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.2f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isPlayingThis) {
                                                    Icon(IosIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                                                } else {
                                                    Text("${ep.episode}", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = "الحلقة ${ep.episode}",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Normal),
                                                color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            EpisodeBadges(
                                                indicators = EpisodeIndicators(
                                                    downloaded = ep.isDownloaded,
                                                    subtitle = ep.hasSubtitle,
                                                    fillerKind = fillerKindAt(
                                                        fillerByAbsolute,
                                                        episodesBeforeSeason,
                                                        ep.episode
                                                    )
                                                ),
                                                iconSize = 16.dp
                                            )
                                        }
                                    }
                                    if (episodeWindow.hasLater(episodesList.size)) {
                                        item {
                                            EpisodeLoadingRow(
                                                remaining = episodeWindow.laterCount(episodesList.size)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Manual ani-api match: close title scores ask once, then remember.
        aniAmbiguous?.let { (provider, candidates) ->
            AlertDialog(
                onDismissRequest = { aniAmbiguous = null },
                title = {
                    Text(
                        "اختار النتيجة الصحيحة — " +
                            com.aria.stream.data.remote.aniapi.AniApiSource.displayName(provider)
                    )
                },
                text = {
                    Column {
                        candidates.forEach { candidate ->
                            TextButton(
                                onClick = {
                                    com.aria.stream.data.remote.aniapi.AniApiSource
                                        .rememberMatch(
                                            context,
                                            parentTmdbId.toIntOrNull(),
                                            if (isTv) currentSeason else 0,
                                            provider,
                                            candidate.id
                                        )
                                    aniAmbiguous = null
                                    aniForced = provider to candidate.id
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    buildString {
                                        append(candidate.title)
                                        if (candidate.episodes.isNotBlank()) {
                                            append(" · ${candidate.episodes} حلقة")
                                        }
                                        if (candidate.type.isNotBlank()) {
                                            append(" · ${candidate.type}")
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { aniAmbiguous = null }) { Text("إلغاء") }
                }
            )
        }

        // Manual MovieBox match: opened from the failure path so the user can pick
        // the right title instead of hitting a dead end.
        MovieBoxOverrideSheet(
            visible = showOverrideSheet,
            parentTmdbId = parentTmdbId,
            originalTitle = overrideOriginalTitle.ifBlank { activeTitle.split("-").first().trim() },
            displayTitle = activeTitle,
            isTv = isTv,
            viewModel = viewModel,
            message = overrideSheetMessage,
            onDismiss = { showOverrideSheet = false }
        )
    }

/** Where the subtitle in use came from, shown as a small line under the status row. */
data class SubtitleProvenance(
    val source: String,
    val name: String = "",
    val automatic: Boolean = true
)

fun SubtitleProvenance.displayLine(): String = buildString {
    append(source)
    append(if (automatic) " · تلقائي" else " · اختيارك")
    if (name.isNotBlank()) {
        append(" · ")
        append(if (name.length > 36) name.take(36) + "…" else name)
    }
}

private fun formatTimeRange(millis: Long): String {
    val totalSeconds = millis / 1000
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    val h = m / 60
    return if (h > 0) {
        String.format("%d:%02d:%02d", h, m % 60, s)
    } else {
        String.format("%02d:%02d", m, s)
    }
}

// ===== Subtitle Sources Helper Composables =====
@Composable
fun SectionHeader(title: String, count: Int, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = color
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            "($count)",
            style = MaterialTheme.typography.labelSmall,
            color = color.copy(alpha = 0.7f)
        )
        Spacer(modifier = Modifier.weight(1f))
        if (count > 0) {
            Text(
                "${count} ترجمة",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
fun SourceSubtitleCard(
    item: SubtitleHelper.SubtitleItem,
    isDownloading: Boolean,
    onDownload: () -> Unit
) {
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 11.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Source badge
            Box(
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .background(
                        when (item.source) {
                            "Subdl" -> Color(0xFF4A90D9).copy(alpha = 0.15f)
                            "OpenSubtitles" -> Color(0xFF7CB342).copy(alpha = 0.15f)
                            "TSDB" -> Color(0xFF8E7CC3).copy(alpha = 0.15f)
                            "subf2m" -> Color(0xFFE07A5F).copy(alpha = 0.15f)
                            "Mirai" -> Color(0xFF3E8E7E).copy(alpha = 0.15f)
                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        }
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    item.source,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = when (item.source) {
                        "Subdl" -> Color(0xFF4A90D9)
                        "OpenSubtitles" -> Color(0xFF7CB342)
                        "TSDB" -> Color(0xFF8E7CC3)
                        "subf2m" -> Color(0xFFE07A5F)
                        "Mirai" -> Color(0xFF3E8E7E)
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.lang,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp
                    )
                    if (item.downloadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = IosIcons.Download,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            "${item.downloadCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            fontSize = 10.sp
                        )
                    }
                }
            }
            if (isDownloading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onDownload, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = IosIcons.Download,
                        contentDescription = "تحميل",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}
