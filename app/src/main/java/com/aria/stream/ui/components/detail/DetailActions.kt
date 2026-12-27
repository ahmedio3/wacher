package com.aria.stream.ui.components.detail

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.data.social.SocialRepository
import com.aria.stream.ui.components.AppMenuCapsule
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaSheet
import com.aria.stream.ui.components.StatusPickerSheet
import com.aria.stream.ui.components.SubtitleSourceSheet
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.social.LikersSheet
import com.aria.stream.ui.screens.AuthSheet
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.userMessageFor
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

/**
 * The actions every detail page shares, whatever catalog the work came
 * from: the floating capsule (share, subtitles, my list with the
 * watch-status long press, poster/backdrop in the dots menu), the like
 * button beside the primary action, the subtitle download sheet, the
 * download quality sheet and the episode state badges. TMDB, MovieBox,
 * MAL and extension pages all draw these, so a work feels the same
 * everywhere instead of each page re-implementing its own copy.
 */

/**
 * The floating action capsule. The caller owns [expanded] so it can lay
 * the dismiss layer under the capsule and over the page, exactly as the
 * TMDB page always has.
 */
@Composable
fun DetailActionCapsule(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    viewModel: MovieViewModel,
    isInMyList: Boolean,
    onToggleMyList: () -> Unit,
    onSaveWithStatus: (String) -> Unit,
    modifier: Modifier = Modifier,
    onShare: (() -> Unit)? = null,
    onDownloadSubtitle: (() -> Unit)? = null,
    posterUrl: String? = null,
    backdropUrl: String? = null,
    imageTitle: String = "",
    onViewImage: ((String, String, String) -> Unit)? = null,
    extraMenuItems: List<AppMenuItem> = emptyList(),
    extraActions: @Composable RowScope.() -> Unit = {},
    isTvSeries: Boolean = false,
) {
    var showStatusPicker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    AppMenuCapsule(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        items = listOfNotNull(
            if (!posterUrl.isNullOrBlank() && onViewImage != null) AppMenuItem(
                label = "عرض الملصق",
                icon = Icons.Outlined.Image,
                onClick = { onViewImage(posterUrl, imageTitle, "poster") }
            ) else null,
            if (!backdropUrl.isNullOrBlank() && onViewImage != null) AppMenuItem(
                label = "عرض الغلاف",
                icon = Icons.Outlined.Landscape,
                onClick = { onViewImage(backdropUrl, imageTitle, "backdrop") }
            ) else null,
        ) + extraMenuItems,
        modifier = modifier
    ) {
        if (onShare != null) {
            DetailCapsuleAction(
                icon = AriaIcons.Share,
                contentDescription = "مشاركة العرض",
                tint = MaterialTheme.colorScheme.onBackground,
                onClick = onShare
            )
        }
        if (onDownloadSubtitle != null) {
            DetailCapsuleAction(
                icon = AriaIcons.ClosedCaptions,
                contentDescription = "تنزيل ترجمة",
                tint = MaterialTheme.colorScheme.onBackground,
                onClick = onDownloadSubtitle
            )
        }
        DetailCapsuleAction(
            icon = if (isInMyList) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
            contentDescription = "قائمتي",
            tint = if (isInMyList) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onBackground,
            onClick = onToggleMyList,
            onLongClick = { showStatusPicker = true }
        )
        extraActions()
    }
    if (showStatusPicker) {
        val defaultStatus by viewModel.defaultWatchStatus
            .collectAsStateWithLifecycle()
        StatusPickerSheet(
            currentDefault = defaultStatus,
            isTvSeries = isTvSeries,
            onDismiss = { showStatusPicker = false },
            onStatusSelected = { status ->
                onSaveWithStatus(status)
                showStatusPicker = false
                Toast.makeText(
                    context,
                    "تم الحفظ في قائمتي: " +
                        com.aria.stream.utils.watchStatusLabel(status),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSetAsDefault = { status -> viewModel.setDefaultWatchStatus(status) }
        )
    }
}

/**
 * The like button with its whole logic: live count from Firestore, the
 * likers sheet on long press, sign-in when signed out, and the local
 * mirror behind "أعجبني". [workId] is the work's parent id — a TMDB id,
 * ext_mal<id>, ext_<hash> or mb_<subject> — stored as the mirror's id so
 * every liked list reopens the work through the one opener, and
 * [posterPath] is stored as given (a full URL stays a full URL; only a
 * TMDB path rides the TMDB prefix, in the image layer).
 */
@Composable
fun DetailLikeAction(
    workId: String,
    mediaType: String,
    title: String,
    posterPath: String,
    viewModel: MovieViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mediaKey = remember(mediaType, workId) {
        SocialRepository.mediaKeyForWork(mediaType, workId)
    }
    var currentUid by remember {
        mutableStateOf(FirebaseAuth.getInstance().currentUser?.uid)
    }
    var isLiked by remember(mediaKey) { mutableStateOf(false) }
    var likeCount by remember(mediaKey) { mutableStateOf(0) }
    var likeCountLoading by remember(mediaKey) { mutableStateOf(true) }
    var showLikers by remember { mutableStateOf(false) }
    var showAuthSheet by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener {
            currentUid = it.currentUser?.uid
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    // A listener rather than a one-shot read: the heart and the number
    // follow other accounts liking the same work while the page is open.
    LaunchedEffect(mediaKey, currentUid) {
        if (currentUid == null) {
            isLiked = false
            likeCount = 0
            likeCountLoading = false
            return@LaunchedEffect
        }
        likeCountLoading = true
        try {
            SocialRepository.observeLikeState(mediaKey).collect { state ->
                isLiked = state.liked
                likeCount = state.count
                likeCountLoading = false
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException
            ) throw caught
            // Offline, or the rules are not deployed yet: heart stays neutral.
            likeCountLoading = false
        }
    }

    fun toggleLike() {
        if (currentUid == null) {
            showAuthSheet = true
            return
        }
        val next = !isLiked
        isLiked = next
        likeCount = (likeCount + if (next) 1 else -1).coerceAtLeast(0)
        scope.launch {
            try {
                SocialRepository.setLiked(
                    mediaKey = mediaKey,
                    tmdbId = workId,
                    mediaType = mediaType,
                    title = title,
                    posterPath = posterPath,
                    liked = next
                )
                if (next) {
                    viewModel.recordLike(
                        mediaKey = mediaKey,
                        tmdbId = workId,
                        mediaType = mediaType,
                        title = title,
                        posterPath = posterPath
                    )
                } else {
                    viewModel.forgetLike(mediaKey)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e
                isLiked = !next
                likeCount = (likeCount + if (next) -1 else 1).coerceAtLeast(0)
                Toast.makeText(
                    context,
                    userMessageFor(e, "تعذّر تحديث الإعجاب"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    DetailLikeButton(
        liked = isLiked,
        count = likeCount,
        countLoading = likeCountLoading,
        onToggle = { toggleLike() },
        onLongPress = { showLikers = true },
        modifier = modifier
    )
    if (showLikers) {
        LikersSheet(
            mediaKey = mediaKey,
            totalCount = likeCount,
            onDismiss = { showLikers = false }
        )
    }
    if (showAuthSheet) {
        AuthSheet(
            onDismiss = { showAuthSheet = false },
            onSignedIn = { showAuthSheet = false }
        )
    }
}

/**
 * Subtitle download for one work/episode, the same sheet and save path
 * the TMDB page uses. [workId] is the parent id the saved subtitle is
 * filed under, so episode rows can badge it later.
 */
@Composable
fun SubtitleDownloadSheet(
    workId: String,
    title: String,
    posterPath: String,
    isTv: Boolean,
    season: Int,
    episode: Int,
    viewModel: MovieViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AriaSheet(
        onDismissRequest = onDismiss,
        dragHandle = null,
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
                tmdbId = workId,
                isTv = isTv,
                season = season,
                episode = episode,
                titleFallback = title,
                onNavigateBack = onDismiss,
                onSubtitleLoaded = { file, language, langCode, source, name,
                                     matchedEpisode, batchId ->
                    viewModel.saveSubtitleDownload(
                        tmdbId = workId,
                        title = title,
                        posterPath = posterPath,
                        language = language,
                        languageCode = langCode,
                        source = source,
                        localFilePath = file.absolutePath,
                        mediaType = if (isTv) "tv" else "movie",
                        season = season,
                        episode = if (matchedEpisode > 0) matchedEpisode
                        else episode,
                        fileName = name,
                        batchId = batchId,
                        releaseName = name
                    )
                    // Keep the sheet open so more subtitles can follow.
                },
                onBatchComplete = { _, count, releaseName ->
                    val msg = if (count > 1) {
                        "تم تنزيل $count ترجمة ($releaseName)"
                    } else {
                        "تم تنزيل الترجمة ($releaseName)"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

/**
 * Picking a download quality from the files a source returned. One
 * sheet for extension and MAL downloads, so neither silently takes the
 * highest quality.
 */
@Composable
fun DownloadQualitySheet(
    files: List<VideoFile>,
    sourceLabel: String,
    onDismiss: () -> Unit,
    onPick: (VideoFile) -> Unit,
) {
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "اختر جودة التنزيل",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "من $sourceLabel، وسيُوسم التنزيل باسم المصدر.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
            files.forEach { file ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .pressClickable { onPick(file) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = AriaIcons.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = com.aria.stream.utils.QualityLabels
                                .rowLabel(file.sizeString, file.resolution),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sub = file.streamType.uppercase()
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The small state line under an episode title: downloaded, has a saved
 * subtitle, last watched, and how far into it he got. Drawn only when
 * at least one state is true.
 */
@Composable
fun EpisodeStateBadges(
    isDownloaded: Boolean = false,
    hasSubtitle: Boolean = false,
    isLastWatched: Boolean = false,
    progressFraction: Float? = null,
    modifier: Modifier = Modifier,
) {
    if (!isDownloaded && !hasSubtitle && !isLastWatched &&
        (progressFraction == null || progressFraction <= 0f)
    ) return
    Column(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (isLastWatched) EpisodeBadge("آخر مشاهدة")
            if (isDownloaded) EpisodeBadge("منزّلة")
            if (hasSubtitle) EpisodeBadge("لها ترجمة")
        }
        if (progressFraction != null && progressFraction > 0f) {
            Spacer(modifier = Modifier.height(5.dp))
            LinearProgressIndicator(
                progress = { progressFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun EpisodeBadge(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
