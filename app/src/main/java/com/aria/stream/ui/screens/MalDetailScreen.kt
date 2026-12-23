package com.aria.stream.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.extensions.ExtensionDetailItem
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionProviderInfo
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import com.aria.stream.mal.MalEpisode
import com.aria.stream.mal.MalMatchStore
import com.aria.stream.mal.MalMatching
import com.aria.stream.mal.MalProviderMatch
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.AriaSheet
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.detail.DetailBackButton
import com.aria.stream.ui.components.detail.DetailHeader
import com.aria.stream.ui.components.detail.DetailOverviewSection
import com.aria.stream.ui.components.detail.DetailPrimaryActionButton
import com.aria.stream.ui.components.detail.DetailSkeleton
import com.aria.stream.ui.components.detail.ErrorContent
import com.aria.stream.ui.components.floatingMaterial
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.ArabicPlural
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/**
 * MAL detail page: the anime catalog entry with MAL's own episode
 * order. Entering an episode offers only the installed anime
 * extensions as sources — no AFY/HI/ST/MB here — matched by title,
 * with a manual pick (saved) whenever the match is not confident.
 */
@Composable
fun MalDetailScreen(
    malId: Int,
    titleParams: String = "",
    posterParams: String = "",
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onPlayClick: (mediaId: String, title: String) -> Unit,
    onOpenExtensions: () -> Unit,
) {
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()
    val installed by ExtensionHost.installed.collectAsStateWithLifecycle()

    var anime by remember(malId) { mutableStateOf<MalAnime?>(null) }
    var episodes by remember(malId) { mutableStateOf<List<MalEpisode>>(emptyList()) }
    var isLoading by remember(malId) { mutableStateOf(true) }
    var errorMessage by remember(malId) { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var visibleCount by remember(malId) { mutableIntStateOf(30) }

    LaunchedEffect(malId, retryTrigger) {
        isLoading = true
        errorMessage = null
        val detailDeferred = async { MalClient.detail(malId) }
        val episodesDeferred = async { MalClient.episodes(malId) }
        detailDeferred.await()
            .onSuccess { loaded ->
                anime = loaded
                viewModel.rememberPlaybackSource(
                    parentId = malParentId(malId),
                    title = loaded.title,
                    posterPath = loaded.posterUrl.orEmpty(),
                    isMovieBox = false
                )
            }
            .onFailure { errorMessage = MalClient.errorMessage(it) }
        episodesDeferred.await().onSuccess { episodes = it }
        isLoading = false
    }

    val loaded = anime
    // MAL lists episodes itself; when its episode endpoint is empty
    // (some movies, unannounced runs) the known count still gives a
    // numbered list, and a movie is one entry.
    val shownEpisodes = remember(loaded, episodes) {
        when {
            loaded == null -> emptyList()
            loaded.isMovie -> listOf(
                MalEpisode(1, loaded.titleEnglish ?: loaded.title, null, null)
            )
            episodes.isNotEmpty() -> episodes
            (loaded.episodes ?: 0) > 0 -> (1..loaded.episodes!!).map {
                MalEpisode(it, null, null, null)
            }
            else -> emptyList()
        }
    }

    // Anime sources only. Witanime and Akwam declare TvSeries/Movie
    // in the repository index, so the filter keeps series-capable
    // providers and orders declared-anime ones first; a film-only
    // provider simply never appears here.
    val animeProviders = remember(providers) {
        providers
            .filter { provider ->
                provider.types.any {
                    it in ANIME_PROVIDER_TYPES || it == "TvSeries"
                }
            }
            .sortedByDescending { provider ->
                provider.types.any { it in ANIME_PROVIDER_TYPES }
            }
    }
    fun labelFor(provider: ExtensionProviderInfo): String {
        val siblings = providers.count {
            it.extensionInternalName == provider.extensionInternalName
        }
        return if (siblings > 1) provider.providerName
        else installed.firstOrNull {
            it.internalName == provider.extensionInternalName
        }?.name ?: provider.providerName
    }

    var sourceEpisode by remember { mutableStateOf<MalEpisode?>(null) }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 44.dp)
        ) {
            when {
                isLoading && loaded == null -> item(key = "skeleton") { DetailSkeleton() }
                errorMessage != null && loaded == null -> item(key = "error") {
                    Spacer(modifier = Modifier.height(120.dp))
                    ErrorContent(errorMessage!!, onRetry = { retryTrigger++ })
                }
                loaded != null -> {
                    item(key = "header") {
                        DetailHeader(
                            backdropUrl = loaded.posterUrl ?: posterParams,
                            title = loaded.title.ifBlank { titleParams },
                            year = loaded.year?.toString(),
                            rating = loaded.score ?: 0.0,
                            metaText = malMetaText(loaded, shownEpisodes.size),
                            genres = loaded.genres,
                            backdropHeight = 264.dp,
                            centerPosterUrl = loaded.posterUrl ?: posterParams,
                            genresCentered = false
                        ) {
                            loaded.titleEnglish
                                ?.takeIf { it.isNotBlank() && it != loaded.title }
                                ?.let { english ->
                                    Text(
                                        text = english,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                            if (shownEpisodes.isNotEmpty()) {
                                DetailPrimaryActionButton(
                                    text = if (loaded.isMovie) "مشاهدة الفيلم"
                                    else "مشاهدة الحلقة الأولى",
                                    icon = AriaIcons.PlayCircle,
                                    onClick = { sourceEpisode = shownEpisodes.first() },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            loaded.synopsis?.let { synopsis ->
                                Spacer(modifier = Modifier.height(24.dp))
                                DetailOverviewSection(
                                    title = "القصة",
                                    overview = synopsis,
                                    emptyText = synopsis
                                )
                            }
                        }
                    }
                    if (!loaded.isMovie) {
                        item(key = "episodes-head") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                            ) {
                                Spacer(modifier = Modifier.height(24.dp))
                                Text(
                                    text = "الحلقات",
                                    style = MaterialTheme.typography.titleMedium
                                        .copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "بترتيب MAL، والمصادر إضافات الأنمي المنزلة بس",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                if (shownEpisodes.isEmpty() && !isLoading) {
                                    Text(
                                        text = "MAL لسه ما أعلنش حلقات للعمل ده",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f)
                                    )
                                }
                            }
                        }
                        items(
                            shownEpisodes.take(visibleCount),
                            key = { "mal-ep-${it.number}" }
                        ) { episode ->
                            EpisodeRowBase(
                                onClick = { sourceEpisode = episode },
                                modifier = Modifier.padding(
                                    horizontal = 20.dp, vertical = 6.dp
                                )
                            ) {
                                EpisodeThumb(
                                    raw = loaded.posterUrl ?: posterParams
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = episode.title
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "الحلقة ${episode.number}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = malEpisodeSubtitle(episode),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = AriaIcons.PlayCircle,
                                    contentDescription = "اختيار مصدر الحلقة",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        if (visibleCount < shownEpisodes.size) {
                            item(key = "more-episodes") {
                                AriaOutlinedButton(
                                    onClick = { visibleCount += 30 },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 8.dp)
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = "عرض المزيد " +
                                            "(${shownEpisodes.size - visibleCount} حلقة)",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        DetailBackButton(
            onClick = onBackClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .zIndex(1f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(1f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .height(44.dp)
                .floatingMaterial(
                    shape = RoundedCornerShape(50.dp),
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.outlineVariant
                        .copy(alpha = 0.6f)
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "MAL",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }

    val episode = sourceEpisode
    if (loaded != null && episode != null) {
        MalSourceSheet(
            anime = loaded,
            episode = episode,
            providers = animeProviders,
            labelFor = ::labelFor,
            onDismiss = { sourceEpisode = null },
            onOpenExtensions = {
                sourceEpisode = null
                onOpenExtensions()
            },
            onPlay = { mediaId, playTitle ->
                sourceEpisode = null
                onPlayClick(mediaId, playTitle)
            },
            viewModel = viewModel,
        )
    }
}

private val ANIME_PROVIDER_TYPES = setOf("Anime", "AnimeMovie", "OVA")

/** Work identity for MAL titles; ext_ prefix rides the player path. */
fun malParentId(malId: Int): String = "ext_mal$malId"

// ------------------------------------------------------------ source sheet

private sealed interface ProviderState {
    data object Checking : ProviderState
    data class Matched(
        val match: MalProviderMatch,
        val detail: ExtensionDetailItem,
    ) : ProviderState

    data class Ambiguous(
        val candidates: List<ExtensionSearchItem>,
    ) : ProviderState

    data object NotFound : ProviderState
    data class EpisodeMissing(
        val match: MalProviderMatch,
        val available: Int,
    ) : ProviderState

    data class Failed(val message: String) : ProviderState
}

@Composable
private fun MalSourceSheet(
    anime: MalAnime,
    episode: MalEpisode,
    providers: List<ExtensionProviderInfo>,
    labelFor: (ExtensionProviderInfo) -> String,
    onDismiss: () -> Unit,
    onOpenExtensions: () -> Unit,
    onPlay: (mediaId: String, title: String) -> Unit,
    viewModel: MovieViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { ExtensionHost.manager(context) }
    val states = remember(anime.malId, episode.number) {
        mutableStateMapOf<String, ProviderState>()
    }
    var resolvingProvider by remember { mutableStateOf<String?>(null) }
    var manualFor by remember { mutableStateOf<ExtensionProviderInfo?>(null) }
    var manualCandidates by remember {
        mutableStateOf<List<ExtensionSearchItem>>(emptyList())
    }
    var manualLoading by remember { mutableStateOf(false) }

    suspend fun verifyMatch(
        provider: ExtensionProviderInfo,
        match: MalProviderMatch,
    ): ProviderState {
        val detail = manager.loadDetail(provider.providerName, match.detailUrl)
            .getOrElse { return ProviderState.Failed(ExtensionHost.errorMessage(it)) }
        if (anime.isMovie) return ProviderState.Matched(match, detail)
        val picked = MalMatching.pickEpisode(detail.episodes, episode.number)
        return if (picked != null) {
            ProviderState.Matched(match, detail)
        } else {
            ProviderState.EpisodeMissing(
                match,
                MalMatching.orderedEpisodes(detail.episodes)
                    .maxOfOrNull { it.episode ?: 0 } ?: 0
            )
        }
    }

    suspend fun resolveProvider(provider: ExtensionProviderInfo) {
        states[provider.providerName] = ProviderState.Checking
        val saved = MalMatchStore.saved(context, anime.malId, provider.providerName)
        if (saved != null) {
            states[provider.providerName] = verifyMatch(provider, saved)
            return
        }
        // Romaji first, English second: providers index by one or
        // the other, and the second search only runs when the first
        // found nothing usable.
        var decision: MalMatching.Decision = MalMatching.Decision.NotFound
        var failure: Throwable? = null
        val queries = listOfNotNull(anime.title, anime.titleEnglish)
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        for (query in queries) {
            val result = manager.search(provider.providerName, query)
            result.onSuccess { found ->
                decision = MalMatching.decide(anime, found.items)
            }.onFailure { failure = it }
            if (decision !is MalMatching.Decision.NotFound) break
            if (failure != null) break
        }
        states[provider.providerName] = when (val decided = decision) {
            is MalMatching.Decision.Confident -> {
                val match = MalProviderMatch(
                    providerName = provider.providerName,
                    detailUrl = decided.item.url,
                    providerTitle = decided.item.name,
                    manual = false,
                )
                MalMatchStore.save(context, anime.malId, match)
                verifyMatch(provider, match)
            }
            is MalMatching.Decision.Ambiguous ->
                ProviderState.Ambiguous(decided.candidates)
            MalMatching.Decision.NotFound ->
                if (failure != null) {
                    ProviderState.Failed(ExtensionHost.errorMessage(failure))
                } else {
                    ProviderState.NotFound
                }
        }
    }

    LaunchedEffect(anime.malId, episode.number, providers) {
        providers.map { provider ->
            async { resolveProvider(provider) }
        }.awaitAll()
    }

    fun playFrom(
        provider: ExtensionProviderInfo,
        state: ProviderState.Matched,
        download: Boolean,
    ) {
        if (resolvingProvider != null) return
        resolvingProvider = provider.providerName
        scope.launch {
            val data = if (anime.isMovie) {
                state.detail.dataUrl ?: state.detail.url
            } else {
                MalMatching.pickEpisode(state.detail.episodes, episode.number)
                    ?.data
            }
            if (data.isNullOrBlank()) {
                Toast.makeText(
                    context,
                    "الحلقة دي مش موجودة عند ${labelFor(provider)}",
                    Toast.LENGTH_LONG
                ).show()
                resolvingProvider = null
                return@launch
            }
            manager.loadLinks(provider.providerName, data)
                .onSuccess { links ->
                    val files = links.streams
                        .map {
                            ExtensionHost.streamToVideoFile(
                                it, 1, episode.number
                            )
                        }
                        .sortedByDescending { it.resolution }
                    if (files.isEmpty()) {
                        Toast.makeText(
                            context,
                            "${labelFor(provider)} مرجّعش روابط تشغيل للحلقة دي",
                            Toast.LENGTH_LONG
                        ).show()
                    } else if (download) {
                        val downloadable = files.filter { it.streamType != "hls" }
                        if (downloadable.isEmpty()) {
                            Toast.makeText(
                                context,
                                "الروابط المتاحة HLS بس، والتنزيل مش بيدعمها لسه",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            val file = downloadable.first()
                            viewModel.requestDownload(
                                mediaId = malParentId(anime.malId),
                                title = anime.title,
                                posterPath = anime.posterUrl.orEmpty(),
                                stillPath = anime.posterUrl.orEmpty(),
                                mediaType = if (anime.isMovie) "movie" else "tv",
                                season = 1,
                                episode = episode.number,
                                quality = if (file.resolution > 0) {
                                    "${file.resolution}p"
                                } else {
                                    "جودة غير محددة"
                                },
                                customUrl = file.url,
                                customHeaders = file.headers,
                                source = ExtensionHost.downloadSourceFor(
                                    labelFor(provider)
                                ),
                                expectedSizeBytes = file.size
                            )
                            Toast.makeText(
                                context, "بدأ التنزيل", Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        }
                    } else {
                        val parentId = malParentId(anime.malId)
                        val mediaId = ExtensionHost.mediaIdFor(
                            parentId, 1, episode.number, isTv = !anime.isMovie
                        )
                        ExtensionHost.playbackSession =
                            ExtensionHost.PlaybackSession(
                                mediaId = mediaId,
                                parentId = parentId,
                                title = anime.title,
                                providerName = provider.providerName,
                                extensionLabel = labelFor(provider),
                                posterUrl = anime.posterUrl.orEmpty(),
                                season = 1,
                                episode = episode.number,
                                isTv = !anime.isMovie,
                                files = files,
                                subtitles = links.subtitles,
                                detailUrl = state.match.detailUrl,
                                // MAL order in the player tab too: the
                                // provider's episodes renumbered to
                                // this MAL entry's season.
                                episodes = MalMatching
                                    .orderedEpisodes(state.detail.episodes)
                                    .map { it.copy(season = 1) },
                            )
                        onPlay(
                            mediaId,
                            if (anime.isMovie) anime.title
                            else "${anime.title} - الحلقة ${episode.number}"
                        )
                    }
                }
                .onFailure {
                    Toast.makeText(
                        context,
                        ExtensionHost.errorMessage(it),
                        Toast.LENGTH_LONG
                    ).show()
                }
            resolvingProvider = null
        }
    }

    fun openManual(provider: ExtensionProviderInfo) {
        manualFor = provider
        val state = states[provider.providerName]
        if (state is ProviderState.Ambiguous) {
            manualCandidates = state.candidates
            manualLoading = false
            return
        }
        manualCandidates = emptyList()
        manualLoading = true
        scope.launch {
            val found = mutableListOf<ExtensionSearchItem>()
            val queries = listOfNotNull(anime.title, anime.titleEnglish)
                .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            for (query in queries) {
                manager.search(provider.providerName, query).onSuccess { result ->
                    result.items.forEach { item ->
                        if (found.none { it.url == item.url }) found += item
                    }
                }
            }
            manualCandidates = found
            manualLoading = false
        }
    }

    fun pickManual(provider: ExtensionProviderInfo, item: ExtensionSearchItem) {
        val match = MalProviderMatch(
            providerName = provider.providerName,
            detailUrl = item.url,
            providerTitle = item.name,
            manual = true,
        )
        MalMatchStore.save(context, anime.malId, match)
        manualFor = null
        scope.launch {
            val verified = verifyMatch(provider, match)
            states[provider.providerName] = verified
            if (verified is ProviderState.Matched) {
                playFrom(provider, verified, download = false)
            }
        }
    }

    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val manual = manualFor
            if (manual != null) {
                Text(
                    text = "اختار العمل عند ${labelFor(manual)}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "المطابقة مش واثقة، فالاختيار ليك وهيتحفظ للعمل ده",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                when {
                    manualLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text(
                            text = "جاري البحث عند ${labelFor(manual)}…",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    manualCandidates.isEmpty() -> Text(
                        text = "مفيش نتائج عند ${labelFor(manual)} للعمل ده",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground
                            .copy(alpha = 0.65f)
                    )
                    else -> Column(
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        manualCandidates.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .pressClickable { pickManual(manual, item) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                EpisodeThumb(raw = item.posterUrl.orEmpty())
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            item.year?.toString(),
                                            item.type,
                                        ).joinToString(" • "),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f)
                                    )
                                }
                            }
                        }
                    }
                }
                AriaOutlinedButton(
                    onClick = { manualFor = null },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(text = "رجوع للمصادر", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Text(
                    text = if (anime.isMovie) "مصادر الفيلم"
                    else "مصادر الحلقة ${episode.number}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "إضافات الأنمي المنزلة بس، وكل مصدر لوحده من غير تبديل تلقائي",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                if (providers.isEmpty()) {
                    Text(
                        text = "مفيش إضافات أنمي منزلة ومفعلة لسه",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    AriaOutlinedButton(
                        onClick = onOpenExtensions,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(
                            text = "افتح الإضافات في الإعدادات",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                providers.forEach { provider ->
                    val state = states[provider.providerName]
                        ?: ProviderState.Checking
                    ProviderSourceRow(
                        label = labelFor(provider),
                        state = state,
                        resolving = resolvingProvider == provider.providerName,
                        onPlay = {
                            if (state is ProviderState.Matched) {
                                playFrom(provider, state, download = false)
                            } else if (state is ProviderState.Ambiguous ||
                                state is ProviderState.NotFound ||
                                state is ProviderState.EpisodeMissing
                            ) {
                                openManual(provider)
                            } else if (state is ProviderState.Failed) {
                                scope.launch { resolveProvider(provider) }
                            }
                        },
                        onDownload = {
                            if (state is ProviderState.Matched) {
                                playFrom(provider, state, download = true)
                            }
                        },
                        onChangeMatch = { openManual(provider) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderSourceRow(
    label: String,
    state: ProviderState,
    resolving: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onChangeMatch: () -> Unit,
) {
    val (status, actionable) = when (state) {
        ProviderState.Checking -> "جاري المطابقة…" to false
        is ProviderState.Matched ->
            (if (resolving) "جاري جلب الروابط…"
            else "جاهز: ${state.match.providerTitle}") to true
        is ProviderState.Ambiguous ->
            "المطابقة مش واثقة، اضغط واختار العمل بنفسك" to true
        ProviderState.NotFound ->
            "العمل مش موجود عند المصدر ده، اضغط للبحث اليدوي" to true
        is ProviderState.EpisodeMissing ->
            "العمل موجود بس الحلقة لسه ما وصلتش " +
                "(آخر حلقة ${state.available})، اضغط لتغيير المطابقة" to true
        is ProviderState.Failed -> "${state.message}، اضغط لإعادة المحاولة" to true
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (actionable) Modifier.pressClickable(onClick = onPlay)
                else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state is ProviderState.Checking || resolving) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
        } else {
            Icon(
                imageVector = AriaIcons.PlayCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = status,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (state is ProviderState.Matched) {
            AriaIconButton(onClick = onChangeMatch, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = AriaIcons.Refresh,
                    contentDescription = "تغيير مطابقة $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
            AriaIconButton(onClick = onDownload, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = AriaIcons.Download,
                    contentDescription = "تنزيل من $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private fun malMetaText(anime: MalAnime, episodeCount: Int): String {
    val parts = mutableListOf<String>()
    parts += when (anime.type) {
        "TV" -> "أنمي"
        "Movie" -> "فيلم أنمي"
        "OVA" -> "OVA"
        "ONA" -> "ONA"
        "Special" -> "خاص"
        else -> anime.type ?: "أنمي"
    }
    if (!anime.isMovie && episodeCount > 0) {
        parts += ArabicPlural.episodes(episodeCount)
    }
    anime.duration?.let { parts += it }
    when (anime.status) {
        "Finished Airing" -> parts += "مكتمل"
        "Currently Airing" -> parts += "مستمر"
        "Not yet aired" -> parts += "لسه ما بدأش"
    }
    anime.studios.firstOrNull()?.let { parts += it }
    return parts.joinToString(" • ")
}

private fun malEpisodeSubtitle(episode: MalEpisode): String {
    val parts = mutableListOf("الحلقة ${episode.number}")
    episode.aired?.take(10)?.let { parts += it }
    episode.score?.takeIf { it > 0 }?.let {
        parts += String.format(java.util.Locale.US, "%.1f", it)
    }
    if (episode.filler) parts += "فلر"
    if (episode.recap) parts += "ملخص"
    return parts.joinToString(" • ")
}
