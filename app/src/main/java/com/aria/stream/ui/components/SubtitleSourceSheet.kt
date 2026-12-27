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
import com.aria.stream.ui.viewmodel.SubtitleProviderMemory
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
    /**
     * False inside the player's subtitle drawer, which floats its own close
     * and back buttons over the content: no drag handle and no fixed title
     * row taking space above every page.
     */
    showHeader: Boolean = true,
    /** Top content padding that lets pages scroll under those floating buttons. */
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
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
    // Loading and downloading, per source: one provider finishing must not
    // switch off another provider's spinner or download marker.
    val loadingBySource = remember { mutableStateMapOf<String, Boolean>() }
    val downloadingBySource = remember { mutableStateMapOf<String, String?>() }
    // Per-title provider memory (1.4.3): a title that already has a
    // provider opens straight on it; a new title starts at the picker,
    // where the most recently used provider is marked instead.
    var rememberedProvider by remember(tmdbId, isTv) {
        mutableStateOf(SubtitleProviderMemory.forWork(context, tmdbId, isTv))
    }
    var lastUsedProvider by remember(tmdbId) {
        mutableStateOf(SubtitleProviderMemory.lastUsed(context))
    }
    var rememberedPreview by remember(tmdbId, isTv) {
        mutableStateOf(SubtitleProviderMemory.previewFor(context, tmdbId, isTv))
    }
    // The file a download just produced, held until its batch completes so
    // the memory records the provider only on a real success.
    var pendingDownloadFile by remember { mutableStateOf<File?>(null) }
    var currentSubPage by remember {
        mutableIntStateOf(
            if (initialPage == 0) {
                rememberedProvider?.let { SubtitleProviderMemory.pageOf(it) } ?: 0
            } else {
                initialPage
            }
        )
    }

    // Wraps the caller's callbacks for one provider page: a completed
    // batch makes that provider this title's remembered provider.
    fun loadedFor(provider: String): (File, String, String, String, String, Int, String) -> Unit =
        { file, language, languageCode, source, name, matchedEpisode, batchId ->
            if (pendingDownloadFile == null) pendingDownloadFile = file
            onSubtitleLoaded(file, language, languageCode, source, name, matchedEpisode, batchId)
        }
    fun batchFor(provider: String): (String, Int, String) -> Unit =
        { batchId, count, releaseName ->
            if (count > 0) {
                SubtitleProviderMemory.remember(
                    context, tmdbId, provider, pendingDownloadFile, isTv
                )
                rememberedProvider = provider
                lastUsedProvider = provider
                rememberedPreview = SubtitleProviderMemory.previewFor(context, tmdbId, isTv)
            }
            pendingDownloadFile = null
            onBatchComplete(batchId, count, releaseName)
        }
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
                onError = onError,
                searchTitle = titleFallback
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
            if (showHeader) Box(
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

            if (showHeader) {
            // Header with navigation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (subtitlePage > 0) {
                    AriaIconButton(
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

                AriaIconButton(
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

            }

            // Error banner
            val activeError = downloadError
                ?: when (subtitlePage) {
                    2 -> subdlError
                    3 -> openSubError
                    4 -> tsdbError
                    5 -> subf2mError
                    6 -> miraiError
                    else -> null
                }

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
                        AriaIconButton(
                            onClick = {
                                downloadError = null; subdlError = null
                                openSubError = null; tsdbError = null
                                subf2mError = null; miraiError = null
                            },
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
                                .verticalScroll(rememberScrollState())
                                .padding(top = topInset),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "اختر مزوّد الترجمة المفضل للبحث عن ملفات الترجمة المتوافقة:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )

                            // What the remembered provider last delivered for
                            // this title, in its own first lines, so the
                            // choice is made on the text itself.
                            if (rememberedProvider != null && rememberedPreview.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "آخر ترجمة نجحت لهذا العمل من ${SubtitleProviderMemory.label(rememberedProvider!!)}:",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = rememberedPreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                            }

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
                                        badge = when {
                                            rememberedProvider == "moviebox" -> "محفوظ لهذا العمل"
                                            rememberedProvider == null && lastUsedProvider == "moviebox" -> "آخر استخدام"
                                            else -> null
                                        },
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
                                        subtitle = "مكتبة ضخمة للترجمات العربية بمختلف مستويات الجودة",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFF4A90D9),
                                        iconBg = Color(0xFF4A90D9).copy(alpha = 0.12f),
                                        badge = when {
                                            rememberedProvider == "subdl" -> "محفوظ لهذا العمل"
                                            rememberedProvider == null && lastUsedProvider == "subdl" -> "آخر استخدام"
                                            else -> null
                                        },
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
                                        subtitle = "مطابقة دقيقة بالبصمة الرقمية وحجم الفيديو ومعدل الإطارات",
                                        icon = AriaIcons.ClosedCaptions,
                                        iconTint = Color(0xFF7CB342),
                                        iconBg = Color(0xFF7CB342).copy(alpha = 0.12f),
                                        badge = when {
                                            rememberedProvider == "opensubtitles" -> "محفوظ لهذا العمل"
                                            rememberedProvider == null && lastUsedProvider == "opensubtitles" -> "آخر استخدام"
                                            else -> null
                                        },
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
                                        badge = when {
                                            rememberedProvider == "tsdb" -> "محفوظ لهذا العمل"
                                            rememberedProvider == null && lastUsedProvider == "tsdb" -> "آخر استخدام"
                                            else -> null
                                        },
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
                                        badge = when {
                                            rememberedProvider == "subf2m" -> "محفوظ لهذا العمل"
                                            rememberedProvider == null && lastUsedProvider == "subf2m" -> "آخر استخدام"
                                            else -> null
                                        },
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
                                        badge = when {
                                            rememberedProvider == "mirai" -> "محفوظ لهذا العمل"
                                            rememberedProvider == null && lastUsedProvider == "mirai" -> "آخر استخدام"
                                            else -> null
                                        },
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
                    1 -> SubtitleSourcePage(
                        sourceKey = "moviebox",
                        topInset = topInset,
                        subs = searchSubsList,
                        onSubsChange = { searchSubsList = it },
                        onErrorChange = {},
                        loadingBySource = loadingBySource,
                        downloadingBySource = downloadingBySource,
                        inputsKey = providerInputsKey,
                        loadedInputs = loadedProviderInputs,
                        statusText = when {
                            searchSubsOffline -> "تعذر البحث"
                            searchSubsList != null -> "${searchSubsList?.size ?: 0} ترجمة متاحة"
                            else -> "جارٍ البحث..."
                        },
                        loadingText = "جارٍ البحث في MovieBox...",
                        emptyText = "لا توجد ترجمات متاحة من MovieBox لهذا المحتوى.",
                        offlineText = if (searchSubsOffline) {
                            com.aria.stream.utils.NetworkMonitor.OFFLINE_MESSAGE
                        } else null,
                        clearOnLoad = false,
                        refreshBlockedByDownload = true,
                        onBeforeRefresh = {
                            com.aria.stream.utils.NetworkMonitor.requestRetry()
                        },
                        fetch = {
                            val result = withContext(Dispatchers.IO) {
                                SubtitleSources.fetchSubtitles(tmdbId, isTv, season, episode, titleFallback)
                            }
                            searchSubsOffline =
                                result is SubtitleSources.SubtitleFetch.NoNetwork
                            result.itemsOrEmpty()
                        },
                        downloadFn = downloadFn,
                        onDownloadError = { downloadError = it },
                        videoFps = videoFps,
                        onSubtitleLoaded = loadedFor("moviebox"),
                        onBatchComplete = batchFor("moviebox")
                    )

                    // ===== PAGE 2: Subdl Results =====
                    2 -> SubtitleSourcePage(
                        sourceKey = "subdl",
                        topInset = topInset,
                        subs = subdlSources,
                        onSubsChange = { subdlSources = it },
                        onErrorChange = { subdlError = it },
                        loadingBySource = loadingBySource,
                        downloadingBySource = downloadingBySource,
                        inputsKey = providerInputsKey,
                        loadedInputs = loadedProviderInputs,
                        loadingText = "جارٍ تحميل ترجمات Subdl...",
                        emptyText = "لا توجد ترجمات متاحة من Subdl.",
                        fetch = { onError ->
                            withContext(Dispatchers.IO) {
                                SubtitleSources.fetchSubdlSubtitles(
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = onError,
                                    searchTitle = titleFallback
                                )
                            }
                        },
                        downloadFn = downloadFn,
                        onDownloadError = { downloadError = it },
                        videoFps = videoFps,
                        onSubtitleLoaded = loadedFor("subdl"),
                        onBatchComplete = batchFor("subdl")
                    )

                    // ===== PAGE 4: TheSubtitleDB Results =====
                    4 -> SubtitleSourcePage(
                        sourceKey = "tsdb",
                        topInset = topInset,
                        subs = tsdbSources,
                        onSubsChange = { tsdbSources = it },
                        onErrorChange = { tsdbError = it },
                        loadingBySource = loadingBySource,
                        downloadingBySource = downloadingBySource,
                        inputsKey = providerInputsKey,
                        loadedInputs = loadedProviderInputs,
                        loadingText = "جارٍ تحميل ترجمات TSDB...",
                        emptyText = "لا توجد ترجمات عربية من TSDB لهذا العنوان.",
                        fetch = { onError ->
                            withContext(Dispatchers.IO) {
                                SubtitleSources.fetchTsdbSubtitles(
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = onError
                                )
                            }
                        },
                        downloadFn = downloadFn,
                        onDownloadError = { downloadError = it },
                        videoFps = videoFps,
                        onSubtitleLoaded = loadedFor("tsdb"),
                        onBatchComplete = batchFor("tsdb")
                    )

                    // ===== PAGE 5: subf2m Results =====
                    5 -> SubtitleSourcePage(
                        sourceKey = "subf2m",
                        topInset = topInset,
                        subs = subf2mSources,
                        onSubsChange = { subf2mSources = it },
                        onErrorChange = { subf2mError = it },
                        loadingBySource = loadingBySource,
                        downloadingBySource = downloadingBySource,
                        inputsKey = providerInputsKey,
                        loadedInputs = loadedProviderInputs,
                        loadingText = "جارٍ تحميل ترجمات subf2m...",
                        emptyText = "لا توجد ترجمات عربية من subf2m لهذا العنوان.",
                        fetch = { onError ->
                            withContext(Dispatchers.IO) {
                                SubtitleSources.fetchSubf2mSubtitles(
                                    title = titleFallback,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = onError
                                )
                            }
                        },
                        downloadFn = downloadFn,
                        onDownloadError = { downloadError = it },
                        videoFps = videoFps,
                        onSubtitleLoaded = loadedFor("subf2m"),
                        onBatchComplete = batchFor("subf2m")
                    )

                    // ===== PAGE 6: Mirai Anime Results =====
                    6 -> SubtitleSourcePage(
                        sourceKey = "mirai",
                        topInset = topInset,
                        subs = miraiSources,
                        onSubsChange = { miraiSources = it },
                        onErrorChange = { miraiError = it },
                        loadingBySource = loadingBySource,
                        downloadingBySource = downloadingBySource,
                        inputsKey = providerInputsKey,
                        loadedInputs = loadedProviderInputs,
                        loadingText = "جارٍ تحميل ترجمات Mirai...",
                        emptyText = "لا توجد ترجمات عربية من Mirai لهذا العنوان.",
                        fetch = { onError ->
                            withContext(Dispatchers.IO) {
                                SubtitleSources.fetchMiraiSubtitles(
                                    title = titleFallback,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                    videoFileName = effectiveVideoFileName,
                                    videoFps = videoFps,
                                    onError = onError
                                )
                            }
                        },
                        downloadFn = downloadFn,
                        onDownloadError = { downloadError = it },
                        videoFps = videoFps,
                        onSubtitleLoaded = loadedFor("mirai"),
                        onBatchComplete = batchFor("mirai")
                    )

                    // ===== PAGE 3: OpenSubtitles Results =====
                    3 -> SubtitleSourcePage(
                        sourceKey = "opensubtitles",
                        topInset = topInset,
                        subs = openSubSources,
                        onSubsChange = { openSubSources = it },
                        onErrorChange = { openSubError = it },
                        loadingBySource = loadingBySource,
                        downloadingBySource = downloadingBySource,
                        inputsKey = providerInputsKey,
                        loadedInputs = loadedProviderInputs,
                        loadingText = "جارٍ تحميل ترجمات OpenSubtitles...",
                        emptyText = "لا توجد ترجمات متاحة من OpenSubtitles.",
                        fetch = { onError -> loadOpenSubtitles(onError) },
                        downloadFn = downloadFn,
                        onDownloadError = { downloadError = it },
                        videoFps = videoFps,
                        onSubtitleLoaded = loadedFor("opensubtitles"),
                        onBatchComplete = batchFor("opensubtitles"),
                        downloadKeyOf = { it.fileId ?: it.url },
                        resolveDownloadUrl = { sub, onError ->
                            if (sub.fileId != null)
                                SubtitleSources.getOpenSubtitleDownloadUrl(sub.fileId, onError) ?: sub.url
                            else sub.url
                        },
                        resolveFailureMessage = "تعذر الحصول على رابط التنزيل من OpenSubtitles."
                    )
                }
            }
        }
    }
}

/**
 * One subtitle source page, shared by all six providers: load once per set
 * of inputs, the count-and-refresh bar, and the results area. Loading and
 * downloading are tracked per source in [loadingBySource] and
 * [downloadingBySource] — they used to be one shared flag and one shared
 * url for every provider, so one source finishing its load switched off
 * another source's spinner while it was still loading (both pages are
 * composed together during the page-switch animation).
 */
@Composable
private fun SubtitleSourcePage(
    sourceKey: String,
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
    subs: List<SubtitleHelper.SubtitleItem>?,
    onSubsChange: (List<SubtitleHelper.SubtitleItem>?) -> Unit,
    onErrorChange: (String?) -> Unit,
    loadingBySource: MutableMap<String, Boolean>,
    downloadingBySource: MutableMap<String, String?>,
    inputsKey: String,
    loadedInputs: MutableMap<String, String>,
    loadingText: String,
    emptyText: String,
    statusText: String? = null,
    offlineText: String? = null,
    /** MovieBox keeps its previous results on screen while re-searching. */
    clearOnLoad: Boolean = true,
    refreshBlockedByDownload: Boolean = false,
    onBeforeRefresh: () -> Unit = {},
    fetch: suspend (onError: (SubtitleHelper.SubtitleError) -> Unit) -> List<SubtitleHelper.SubtitleItem>,
    downloadFn: suspend (downloadUrl: String, onError: (SubtitleHelper.SubtitleError) -> Unit) -> List<Pair<File, Int>>,
    onDownloadError: (String?) -> Unit,
    /** Frame rate of the video being subtitled, for the match badge. */
    videoFps: Double? = null,
    onSubtitleLoaded: (file: File, language: String, languageCode: String, source: String, name: String, matchedEpisode: Int, batchId: String) -> Unit,
    onBatchComplete: (batchId: String, count: Int, releaseName: String) -> Unit,
    downloadKeyOf: (SubtitleHelper.SubtitleItem) -> String = { it.url },
    resolveDownloadUrl: (suspend (SubtitleHelper.SubtitleItem, (SubtitleHelper.SubtitleError) -> Unit) -> String)? = null,
    resolveFailureMessage: String = ""
) {
    val loading = loadingBySource[sourceKey] == true
    val downloadingUrl = downloadingBySource[sourceKey]
    val scope = rememberCoroutineScope()

    suspend fun load() {
        loadingBySource[sourceKey] = true
        if (clearOnLoad) onSubsChange(null)
        onErrorChange(null)
        var fetchError: String? = null
        try {
            val result = fetch { error -> fetchError = error.userMessage }
            onSubsChange(result)
            onErrorChange(fetchError)
            loadedInputs[sourceKey] = inputsKey
        } finally {
            loadingBySource[sourceKey] = false
        }
    }

    LaunchedEffect(inputsKey) {
        if (subs != null && loadedInputs[sourceKey] == inputsKey) return@LaunchedEffect
        load()
    }

    Column(modifier = Modifier.fillMaxSize().padding(top = topInset)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statusText
                    ?: if (subs != null) "${subs.size} ترجمة متاحة" else "جارٍ التحميل...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )

            AriaTextButton(
                onClick = {
                    scope.launch {
                        onBeforeRefresh()
                        load()
                    }
                },
                enabled = !loading && (!refreshBlockedByDownload || downloadingUrl == null),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (loading) {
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
            videoFps = videoFps,
            subs = subs,
            loadingText = loadingText,
            emptyText = emptyText,
            offlineText = offlineText,
            downloadingUrl = downloadingUrl,
            downloadKeyOf = downloadKeyOf,
            onDownload = { sub, key ->
                scope.launch {
                    runSubtitleDownload(
                        sub = sub,
                        downloadKey = key,
                        downloadFn = downloadFn,
                        setDownloading = { downloadingBySource[sourceKey] = it },
                        setError = onDownloadError,
                        onSubtitleLoaded = onSubtitleLoaded,
                        onBatchComplete = onBatchComplete,
                        resolveDownloadUrl = resolveDownloadUrl?.let { resolve ->
                            { onError -> resolve(sub, onError) }
                        },
                        resolveFailureMessage = resolveFailureMessage
                    )
                }
            }
        )
    }
}

@Composable
private fun SourceOptionRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    iconBg: Color,
    /** "محفوظ لهذا العمل" / "آخر استخدام" pill, or null for no pill. */
    badge: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressClickable(tier = PressTier.Large, onClick = onClick)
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (badge != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = badge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
            }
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
            setError(downloadFailure ?: "تعذر تنزيل الترجمة. قد يكون الملف غير مدعوم أو الرابط منتهيًا.")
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
    videoFps: Double? = null,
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
        EmptyState(
            message = offlineText ?: emptyText,
            messageColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsByKey(subs, id = { it.url }) { sub ->
                val key = downloadKeyOf(sub)
                SourceSubtitleCard(
                    videoFps = videoFps,
                    item = sub,
                    isDownloading = downloadingUrl == key,
                    onDownload = { onDownload(sub, key) }
                )
            }
        }
    }
}
