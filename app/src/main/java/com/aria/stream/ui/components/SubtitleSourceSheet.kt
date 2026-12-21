package com.aria.stream.ui.components

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.screens.SectionHeader
import com.aria.stream.ui.screens.SourceSubtitleCard
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.viewmodel.SubtitleHelper
import com.aria.stream.ui.viewmodel.SubtitleDownloader
import com.aria.stream.ui.viewmodel.SubtitleMatching
import com.aria.stream.ui.viewmodel.SubtitleSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import com.aria.stream.utils.itemsByKey

/**
 * Modern iOS-styled subtitle source browser.
 * Shows 3 pages (MovieBox, Subdl, OpenSubtitles) via AnimatedContent.
 * Does NOT assume any container — works inside a drawer OR a ModalBottomSheet.
 */
@Composable
fun SubtitleSourceSheet(
    /** Temporary diagnostics line for the automatic Arabic picker. */
    diagnostics: String? = null,
    tmdbId: String,
    isTv: Boolean,
    season: Int = 0,
    episode: Int = 0,
    titleFallback: String = "",
    initialPage: Int = 0,
    videoFilePath: String = "",
    videoFileName: String = "",
    videoFps: Double? = null,
    context: Context = LocalContext.current,
    onNavigateBack: () -> Unit = {},
    onSubtitleLoaded: (file: File, language: String, languageCode: String, source: String, name: String, matchedEpisode: Int, batchId: String) -> Unit = { _, _, _, _, _, _, _ -> },
    onBatchComplete: (batchId: String, count: Int, releaseName: String) -> Unit = { _, _, _ -> },
    customDownload: (suspend (downloadUrl: String, onError: (SubtitleHelper.SubtitleError) -> Unit) -> List<Pair<File, Int>>)? = null
) {
    // Internal isolated state
    var subtitlePage by remember { mutableIntStateOf(1) }
    var searchSubsList by remember { mutableStateOf<List<SubtitleHelper.SubtitleItem>?>(null) }
    // True when the last search never reached a provider because the phone had
    // no network: the screen says that instead of "no subtitles".
    var searchSubsOffline by remember { mutableStateOf(false) }
    var subdlSources by remember { mutableStateOf<List<SubtitleHelper.SubtitleItem>?>(null) }
    var openSubSources by remember { mutableStateOf<List<SubtitleHelper.SubtitleItem>?>(null) }
    var currentlyDownloadingUrl by remember { mutableStateOf<String?>(null) }
    var currentlyDownloadingSourceUrl by remember { mutableStateOf<String?>(null) }
    var isLoadingSources by remember { mutableStateOf(false) }
    var currentSubPage by remember { mutableIntStateOf(initialPage) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var subdlError by remember { mutableStateOf<String?>(null) }
    var openSubError by remember { mutableStateOf<String?>(null) }
    var tsdbSources by remember { mutableStateOf<List<SubtitleHelper.SubtitleItem>?>(null) }
    var tsdbError by remember { mutableStateOf<String?>(null) }
    var subf2mSources by remember { mutableStateOf<List<SubtitleHelper.SubtitleItem>?>(null) }
    var subf2mError by remember { mutableStateOf<String?>(null) }
    var miraiSources by remember { mutableStateOf<List<SubtitleHelper.SubtitleItem>?>(null) }
    var miraiError by remember { mutableStateOf<String?>(null) }
    // Which inputs each provider page last loaded, so returning to a page shows
    // what it already has instead of starting the network call again.
    val providerInputsKey = "$tmdbId|$isTv|$season|$episode|$videoFilePath"
    val loadedProviderInputs = remember { mutableStateMapOf<String, String>() }

    subtitlePage = currentSubPage

    val defaultDownload: suspend (String, (SubtitleHelper.SubtitleError) -> Unit) -> List<Pair<File, Int>> = { url, onError ->
        SubtitleDownloader.downloadSubtitleStandalone(context, url, UUID.randomUUID().toString(), onError)
    }
    val downloadFn = customDownload ?: defaultDownload

    val effectiveVideoFileName =
        videoFileName.ifBlank { videoFilePath.substringAfterLast('/') }

    suspend fun loadOpenSubtitles(
        onError: (SubtitleHelper.SubtitleError) -> Unit
    ): List<SubtitleHelper.SubtitleItem> {
        val fingerprint = withContext(Dispatchers.IO) {
            SubtitleMatching.buildVideoFingerprint(context, videoFilePath)
        }
        return withContext(Dispatchers.IO) {
            SubtitleSources.fetchOpenSubtitles(
                tmdbId = tmdbId,
                isTv = isTv,
                season = season,
                episode = episode,
                videoFileName = fingerprint?.fileName ?: effectiveVideoFileName,
                videoFps = videoFps ?: fingerprint?.fps,
                movieHash = fingerprint?.movieHash,
                movieFileSize = fingerprint?.fileSize,
                onError = onError
            )
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // iOS Bottom Sheet Drag Handle
            Box(
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
                    .align(Alignment.CenterHorizontally)
            )

            if (!diagnostics.isNullOrBlank()) {
                Text(
                    text = diagnostics,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Header with navigation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (subtitlePage > 0) {
                    IconButton(
                        onClick = { currentSubPage = 0 },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Icon(
                            imageVector = AriaIcons.ChevronRight,
                            contentDescription = "رجوع",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = when (subtitlePage) {
                        0 -> "اختيار مصدر الترجمة"
                        1 -> "بحث MovieBox"
                        2 -> "ترجمات Subdl"
                        3 -> "ترجمات OpenSubtitles"
                        4 -> "ترجمات TSDB"
                        5 -> "ترجمات subf2m"
                        6 -> "ترجمات Mirai"
                        else -> "الترجمة"
                    },
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = AriaIcons.Close,
                        contentDescription = "إغلاق",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Error banner
            val activeError = downloadError
                ?: if (subtitlePage == 2) subdlError
                else if (subtitlePage == 3) openSubError
                else null

            activeError?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = { downloadError = null; subdlError = null; openSubError = null },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(AriaIcons.Close, "إغلاق", modifier = Modifier.size(14.dp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Animated page switcher
            AnimatedContent(
                targetState = subtitlePage,
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally { it } + fadeIn(animationSpec = tween(280)))
                            .togetherWith(slideOutHorizontally { -it / 3 } + fadeOut(animationSpec = tween(200)))
                    } else {
                        (slideInHorizontally { -it } + fadeIn(animationSpec = tween(280)))
                            .togetherWith(slideOutHorizontally { it / 3 } + fadeOut(animationSpec = tween(200)))
                    }
                },
                label = "sub_page",
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                when (page) {
                    // Each branch is one page of the picker. The numbers match
                    // `currentSubPage`; they are not in ascending order below.
                    // ===== PAGE 0: Source Picker (iOS Grouped Style) =====
                    0 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "اختر مزود الترجمة المفضل للبحث عن ملفات الترجمة المتوافقة:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )

                            // iOS Grouped Container
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    // Row 1: MovieBox
                                    SourceOptionRow(
                                        title = "MovieBox",
                                        subtitle = "بحث فوري ومباشر مع توافق تام للمحتوى",
                                        icon = AriaIcons.MovieBox,
                                        iconTint = MaterialTheme.colorScheme.primary,
                                        iconBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        onClick = { currentSubPage = 1 }
                                    )

                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 66.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        thickness = 0.7.dp
                                    )

                                    // Row 2: Subdl
                                    SourceOptionRow(
                                        title = "Subdl",
                                        subtitle = "مكتبة ضخمة للترجمات العربية بمختلف الجودات",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFF4A90D9),
                                        iconBg = Color(0xFF4A90D9).copy(alpha = 0.12f),
                                        onClick = { currentSubPage = 2 }
                                    )

                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 66.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        thickness = 0.7.dp
                                    )

                                    // Row 3: OpenSubtitles
                                    SourceOptionRow(
                                        title = "OpenSubtitles",
                                        subtitle = "مطابقة دقيقة بالهاش وحجم الفيديو ومعدل الإطارات",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFF7CB342),
                                        iconBg = Color(0xFF7CB342).copy(alpha = 0.12f),
                                        onClick = { currentSubPage = 3 }
                                    )

                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 66.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        thickness = 0.7.dp
                                    )

                                    // Row 4: TheSubtitleDB
                                    SourceOptionRow(
                                        title = "TSDB",
                                        subtitle = "تغطية واسعة للأنمي والمسلسلات بترجمات عربية",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFF8E7CC3),
                                        iconBg = Color(0xFF8E7CC3).copy(alpha = 0.12f),
                                        onClick = { currentSubPage = 4 }
                                    )

                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 66.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        thickness = 0.7.dp
                                    )

                                    // Row 5: subf2m
                                    SourceOptionRow(
                                        title = "subf2m",
                                        subtitle = "ترجمات عربية من موقع subf2m.co",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFFE07A5F),
                                        iconBg = Color(0xFFE07A5F).copy(alpha = 0.12f),
                                        onClick = { currentSubPage = 5 }
                                    )

                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 66.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        thickness = 0.7.dp
                                    )

                                    // Row 6: Mirai Anime
                                    SourceOptionRow(
                                        title = "Mirai",
                                        subtitle = "ترجمات أنمي عربية من miraianime.net",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFF3E8E7E),
                                        iconBg = Color(0xFF3E8E7E).copy(alpha = 0.12f),
                                        onClick = { currentSubPage = 6 }
                                    )

                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "بيانات الترجمة من TheSubtitleDB (thesubtitledb.org).\nTSDB لا ترعى هذا التطبيق ولا تتحمل أي مسؤولية عنه.",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    // ===== PAGE 1: MovieBox Search Results =====
                    1 -> {
                        val movieScope = rememberCoroutineScope()

                        LaunchedEffect(tmdbId, isTv, season, episode, videoFilePath) {
                            if (searchSubsList != null && loadedProviderInputs["moviebox"] == providerInputsKey) return@LaunchedEffect
                            currentlyDownloadingUrl = "__loading__"
                            val result = withContext(Dispatchers.IO) {
                                SubtitleSources.fetchSubtitles(tmdbId, isTv, season, episode, titleFallback)
                            }
                            searchSubsOffline = result is SubtitleSources.SubtitleFetch.NoNetwork
                            searchSubsList = result.itemsOrEmpty()
                            currentlyDownloadingUrl = null
                            loadedProviderInputs["moviebox"] = providerInputsKey
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            // Top action bar: sleek iOS refresh pill
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        searchSubsOffline -> "تعذر البحث"
                                        searchSubsList != null -> "${searchSubsList?.size ?: 0} ترجمة متاحة"
                                        else -> "جاري البحث..."
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )

                                TextButton(
                                    onClick = {
                                        movieScope.launch {
                                            com.aria.stream.utils.NetworkMonitor.requestRetry()
                                            currentlyDownloadingUrl = "__loading__"
                                            val result = withContext(Dispatchers.IO) {
                                                SubtitleSources.fetchSubtitles(tmdbId, isTv, season, episode, titleFallback)
                                            }
                                            searchSubsOffline =
                                                result is SubtitleSources.SubtitleFetch.NoNetwork
                                            searchSubsList = result.itemsOrEmpty()
                                            currentlyDownloadingUrl = null
                                        }
                                    },
                                    enabled = currentlyDownloadingUrl == null,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (currentlyDownloadingUrl == "__loading__") {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(AriaIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إعادة البحث", fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            SubtitleResultsSection(
                                subs = searchSubsList,
                                loadingText = "جاري البحث في MovieBox...",
                                emptyText = "لا توجد ترجمات متاحة من MovieBox لهذا المحتوى.",
                                offlineText = if (searchSubsOffline) {
                                    com.aria.stream.utils.NetworkMonitor.OFFLINE_MESSAGE
                                } else null,
                                downloadingUrl = currentlyDownloadingUrl,
                                onDownload = { sub, key ->
                                    movieScope.launch {
                                        runSubtitleDownload(
                                            sub = sub,
                                            downloadKey = key,
                                            downloadFn = downloadFn,
                                            setDownloading = { currentlyDownloadingUrl = it },
                                            setError = { downloadError = it },
                                            onSubtitleLoaded = onSubtitleLoaded,
                                            onBatchComplete = onBatchComplete
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ===== PAGE 2: Subdl Results =====
                    2 -> {
                        LaunchedEffect(tmdbId, isTv, season, episode, videoFilePath) {
                            if (subdlSources != null && loadedProviderInputs["subdl"] == providerInputsKey) return@LaunchedEffect
                            isLoadingSources = true
                            subdlSources = null
                            subdlError = null
                            var fetchError: String? = null
                            val result = withContext(Dispatchers.IO) {
                                SubtitleSources.fetchSubdlSubtitles(
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = { error -> fetchError = error.userMessage }
                                )
                            }
                            subdlSources = result
                            subdlError = fetchError
                            isLoadingSources = false
                            loadedProviderInputs["subdl"] = providerInputsKey
                        }

                        val sourceScope = rememberCoroutineScope()
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (subdlSources != null) "${subdlSources?.size ?: 0} ترجمة متاحة" else "جاري التحميل...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )

                                TextButton(
                                    onClick = {
                                        sourceScope.launch {
                                            isLoadingSources = true
                                            subdlSources = null
                                            subdlError = null
                                            var fetchError: String? = null
                                            val result = withContext(Dispatchers.IO) {
                                                SubtitleSources.fetchSubdlSubtitles(
                                                    tmdbId = tmdbId,
                                                    isTv = isTv,
                                                    season = season,
                                                    episode = episode,
                                                    videoFileName = effectiveVideoFileName,
                                                    videoFps = videoFps,
                                                    onError = { error -> fetchError = error.userMessage }
                                                )
                                            }
                                            subdlSources = result
                                            subdlError = fetchError
                                            isLoadingSources = false
                                        }
                                    },
                                    enabled = !isLoadingSources,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isLoadingSources) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(AriaIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إعادة البحث", fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            SubtitleResultsSection(
                                subs = subdlSources,
                                loadingText = "جاري تحميل ترجمات Subdl...",
                                emptyText = "لا توجد ترجمات متاحة من Subdl.",
                                downloadingUrl = currentlyDownloadingSourceUrl,
                                onDownload = { sub, key ->
                                    sourceScope.launch {
                                        runSubtitleDownload(
                                            sub = sub,
                                            downloadKey = key,
                                            downloadFn = downloadFn,
                                            setDownloading = { currentlyDownloadingSourceUrl = it },
                                            setError = { downloadError = it },
                                            onSubtitleLoaded = onSubtitleLoaded,
                                            onBatchComplete = onBatchComplete
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ===== PAGE 4: TheSubtitleDB Results =====
                    4 -> {
                        LaunchedEffect(tmdbId, isTv, season, episode, videoFilePath) {
                            if (tsdbSources != null && loadedProviderInputs["tsdb"] == providerInputsKey) return@LaunchedEffect
                            isLoadingSources = true
                            tsdbSources = null
                            tsdbError = null
                            var fetchError: String? = null
                            val result = withContext(Dispatchers.IO) {
                                SubtitleSources.fetchTsdbSubtitles(
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = { error -> fetchError = error.userMessage }
                                )
                            }
                            tsdbSources = result
                            loadedProviderInputs["tsdb"] = providerInputsKey
                            tsdbError = fetchError
                            isLoadingSources = false
                        }

                        val tsdbScope = rememberCoroutineScope()
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (tsdbSources != null) "${tsdbSources?.size ?: 0} ترجمة متاحة" else "جاري التحميل...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )

                                TextButton(
                                    onClick = {
                                        tsdbScope.launch {
                                            isLoadingSources = true
                                            tsdbSources = null
                                            tsdbError = null
                                            var fetchError: String? = null
                                            val result = withContext(Dispatchers.IO) {
                                                SubtitleSources.fetchTsdbSubtitles(
                                                    tmdbId = tmdbId,
                                                    isTv = isTv,
                                                    season = season,
                                                    episode = episode,
                                                    videoFileName = effectiveVideoFileName,
                                                    videoFps = videoFps,
                                                    onError = { error -> fetchError = error.userMessage }
                                                )
                                            }
                                            tsdbSources = result
                                            tsdbError = fetchError
                                            isLoadingSources = false
                                        }
                                    },
                                    enabled = !isLoadingSources,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isLoadingSources) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(AriaIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إعادة البحث", fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            SubtitleResultsSection(
                                subs = tsdbSources,
                                loadingText = "جاري تحميل ترجمات TSDB...",
                                emptyText = "لا توجد ترجمات عربية من TSDB لهذا العنوان.",
                                downloadingUrl = currentlyDownloadingSourceUrl,
                                onDownload = { sub, key ->
                                    tsdbScope.launch {
                                        runSubtitleDownload(
                                            sub = sub,
                                            downloadKey = key,
                                            downloadFn = downloadFn,
                                            setDownloading = { currentlyDownloadingSourceUrl = it },
                                            setError = { downloadError = it },
                                            onSubtitleLoaded = onSubtitleLoaded,
                                            onBatchComplete = onBatchComplete
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ===== PAGE 5: subf2m Results =====
                    5 -> {
                        LaunchedEffect(tmdbId, isTv, season, episode, videoFilePath) {
                            if (subf2mSources != null && loadedProviderInputs["subf2m"] == providerInputsKey) return@LaunchedEffect
                            isLoadingSources = true
                            subf2mSources = null
                            subf2mError = null
                            var fetchError: String? = null
                            val result = withContext(Dispatchers.IO) {
                                SubtitleSources.fetchSubf2mSubtitles(
                                    title = titleFallback,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = { error -> fetchError = error.userMessage }
                                )
                            }
                            subf2mSources = result
                            loadedProviderInputs["subf2m"] = providerInputsKey
                            subf2mError = fetchError
                            isLoadingSources = false
                        }

                        val subf2mScope = rememberCoroutineScope()
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (subf2mSources != null) "${subf2mSources?.size ?: 0} ترجمة متاحة" else "جاري التحميل...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )

                                TextButton(
                                    onClick = {
                                        subf2mScope.launch {
                                            isLoadingSources = true
                                            subf2mSources = null
                                            subf2mError = null
                                            var fetchError: String? = null
                                            val result = withContext(Dispatchers.IO) {
                                                SubtitleSources.fetchSubf2mSubtitles(
                                                    title = titleFallback,
                                                    isTv = isTv,
                                                    season = season,
                                                    episode = episode,
                                                    videoFileName = effectiveVideoFileName,
                                                    videoFps = videoFps,
                                                    onError = { error -> fetchError = error.userMessage }
                                                )
                                            }
                                            subf2mSources = result
                                            subf2mError = fetchError
                                            isLoadingSources = false
                                        }
                                    },
                                    enabled = !isLoadingSources,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isLoadingSources) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(AriaIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إعادة البحث", fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            SubtitleResultsSection(
                                subs = subf2mSources,
                                loadingText = "جاري تحميل ترجمات subf2m...",
                                emptyText = "لا توجد ترجمات عربية من subf2m لهذا العنوان.",
                                downloadingUrl = currentlyDownloadingSourceUrl,
                                onDownload = { sub, key ->
                                    subf2mScope.launch {
                                        runSubtitleDownload(
                                            sub = sub,
                                            downloadKey = key,
                                            downloadFn = downloadFn,
                                            setDownloading = { currentlyDownloadingSourceUrl = it },
                                            setError = { downloadError = it },
                                            onSubtitleLoaded = onSubtitleLoaded,
                                            onBatchComplete = onBatchComplete
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ===== PAGE 6: Mirai Anime Results =====
                    6 -> {
                        LaunchedEffect(tmdbId, isTv, season, episode, videoFilePath) {
                            if (miraiSources != null && loadedProviderInputs["mirai"] == providerInputsKey) return@LaunchedEffect
                            isLoadingSources = true
                            miraiSources = null
                            miraiError = null
                            var fetchError: String? = null
                            val result = withContext(Dispatchers.IO) {
                                SubtitleSources.fetchMiraiSubtitles(
                                    title = titleFallback,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = { error -> fetchError = error.userMessage }
                                )
                            }
                            miraiSources = result
                            loadedProviderInputs["mirai"] = providerInputsKey
                            miraiError = fetchError
                            isLoadingSources = false
                        }

                        val miraiScope = rememberCoroutineScope()
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (miraiSources != null) "${miraiSources?.size ?: 0} ترجمة متاحة" else "جاري التحميل...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )

                                TextButton(
                                    onClick = {
                                        miraiScope.launch {
                                            isLoadingSources = true
                                            miraiSources = null
                                            miraiError = null
                                            var fetchError: String? = null
                                            val result = withContext(Dispatchers.IO) {
                                                SubtitleSources.fetchMiraiSubtitles(
                                                    title = titleFallback,
                                                    isTv = isTv,
                                                    season = season,
                                                    episode = episode,
                                                    videoFileName = effectiveVideoFileName,
                                                    videoFps = videoFps,
                                                    onError = { error -> fetchError = error.userMessage }
                                                )
                                            }
                                            miraiSources = result
                                            miraiError = fetchError
                                            isLoadingSources = false
                                        }
                                    },
                                    enabled = !isLoadingSources,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isLoadingSources) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(AriaIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إعادة البحث", fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            SubtitleResultsSection(
                                subs = miraiSources,
                                loadingText = "جاري تحميل ترجمات Mirai...",
                                emptyText = "لا توجد ترجمات عربية من Mirai لهذا العنوان.",
                                downloadingUrl = currentlyDownloadingSourceUrl,
                                onDownload = { sub, key ->
                                    miraiScope.launch {
                                        runSubtitleDownload(
                                            sub = sub,
                                            downloadKey = key,
                                            downloadFn = downloadFn,
                                            setDownloading = { currentlyDownloadingSourceUrl = it },
                                            setError = { downloadError = it },
                                            onSubtitleLoaded = onSubtitleLoaded,
                                            onBatchComplete = onBatchComplete
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ===== PAGE 3: OpenSubtitles Results =====
                    3 -> {
                        LaunchedEffect(tmdbId, isTv, season, episode, videoFilePath) {
                            if (openSubSources != null && loadedProviderInputs["opensubtitles"] == providerInputsKey) return@LaunchedEffect
                            isLoadingSources = true
                            openSubSources = null
                            openSubError = null
                            var fetchError: String? = null
                            val result = loadOpenSubtitles { error ->
                                fetchError = error.userMessage
                            }
                            openSubSources = result
                            loadedProviderInputs["opensubtitles"] = providerInputsKey
                            openSubError = fetchError
                            isLoadingSources = false
                        }

                        val sourceScope = rememberCoroutineScope()
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (openSubSources != null) "${openSubSources?.size ?: 0} ترجمة متاحة" else "جاري التحميل...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )

                                TextButton(
                                    onClick = {
                                        sourceScope.launch {
                                            isLoadingSources = true
                                            openSubSources = null
                                            openSubError = null
                                            var fetchError: String? = null
                                            val result = loadOpenSubtitles { error ->
                                                fetchError = error.userMessage
                                            }
                                            openSubSources = result
                                            openSubError = fetchError
                                            isLoadingSources = false
                                        }
                                    },
                                    enabled = !isLoadingSources,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isLoadingSources) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(AriaIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إعادة البحث", fontSize = 12.sp)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            SubtitleResultsSection(
                                subs = openSubSources,
                                loadingText = "جاري تحميل ترجمات OpenSubtitles...",
                                emptyText = "لا توجد ترجمات متاحة من OpenSubtitles.",
                                downloadingUrl = currentlyDownloadingSourceUrl,
                                downloadKeyOf = { it.fileId ?: it.url },
                                onDownload = { sub, key ->
                                    sourceScope.launch {
                                        runSubtitleDownload(
                                            sub = sub,
                                            downloadKey = key,
                                            downloadFn = downloadFn,
                                            setDownloading = { currentlyDownloadingSourceUrl = it },
                                            setError = { downloadError = it },
                                            onSubtitleLoaded = onSubtitleLoaded,
                                            onBatchComplete = onBatchComplete,
                                            resolveDownloadUrl = { onError ->
                                                if (sub.fileId != null)
                                                    SubtitleSources.getOpenSubtitleDownloadUrl(sub.fileId, onError) ?: sub.url
                                                else sub.url
                                            },
                                            resolveFailureMessage = "تعذر الحصول على رابط التحميل من OpenSubtitles.",
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceOptionRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    iconBg: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = AriaIcons.ChevronLeft,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * One subtitle download, shared by every source page so the batch id, the
 * per-file callback and the "nothing saved" error can only be fixed once.
 */
private suspend fun runSubtitleDownload(
    sub: SubtitleHelper.SubtitleItem,
    downloadKey: String,
    downloadFn: suspend (downloadUrl: String, onError: (SubtitleHelper.SubtitleError) -> Unit) -> List<Pair<File, Int>>,
    setDownloading: (String?) -> Unit,
    setError: (String?) -> Unit,
    onSubtitleLoaded: (file: File, language: String, languageCode: String, source: String, name: String, matchedEpisode: Int, batchId: String) -> Unit,
    onBatchComplete: (batchId: String, count: Int, releaseName: String) -> Unit,
    resolveDownloadUrl: (suspend (onError: (SubtitleHelper.SubtitleError) -> Unit) -> String)? = null,
    resolveFailureMessage: String = ""
) {
    setDownloading(downloadKey)
    setError(null)
    val batchId = UUID.randomUUID().toString()
    var downloadFailure: String? = null
    val downloadUrl = if (resolveDownloadUrl != null) {
        resolveDownloadUrl { error -> downloadFailure = error.userMessage }
    } else {
        sub.url
    }
    if (downloadUrl.isEmpty()) {
        setError(downloadFailure ?: resolveFailureMessage)
    } else {
        val files = downloadFn(downloadUrl) { error ->
            downloadFailure = error.userMessage
        }
        var savedCount = 0
        for ((file, matchedEp) in files) {
            onSubtitleLoaded(file, sub.lang, sub.langCode, sub.source, sub.name, matchedEp, batchId)
            savedCount++
        }
        if (savedCount > 0) {
            onBatchComplete(batchId, savedCount, sub.name)
        } else {
            setError(downloadFailure ?: "تعذر تحميل الترجمة. قد يكون الملف غير مدعوم أو الرابط منتهيًا.")
        }
    }
    setDownloading(null)
}

/**
 * The results area every source page shows: a spinner while loading, one line
 * when the source has nothing, otherwise the subtitle cards.
 */
@Composable
private fun SubtitleResultsSection(
    subs: List<SubtitleHelper.SubtitleItem>?,
    loadingText: String,
    emptyText: String,
    /** Shown instead of [emptyText] when the search never reached a provider. */
    offlineText: String? = null,
    downloadingUrl: String?,
    downloadKeyOf: (SubtitleHelper.SubtitleItem) -> String = { it.url },
    onDownload: (SubtitleHelper.SubtitleItem, String) -> Unit
) {
    if (subs == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 2.5.dp)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = loadingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
        }
    } else if (subs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = offlineText ?: emptyText,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsByKey(subs, id = { it.url }) { sub ->
                val key = downloadKeyOf(sub)
                SourceSubtitleCard(
                    item = sub,
                    isDownloading = downloadingUrl == key,
                    onDownload = { onDownload(sub, key) }
                )
            }
        }
    }
}
