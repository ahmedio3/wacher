package com.aria.stream.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionProviderInfo
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.extensions.MainPageSection
import com.aria.stream.ui.components.AriaChip
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.PosterLabelBadge
import com.aria.stream.ui.components.SkeletonBlock
import com.aria.stream.ui.components.WideListModeToggle
import com.aria.stream.ui.components.WideShowRow
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls
import com.aria.stream.ui.components.navigation.extensionBadgeLabel
import com.aria.stream.ui.components.navigation.extensionTypeLabel
import com.aria.stream.ui.components.rememberWideListMode
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.ArabicPlural
import com.aria.stream.utils.itemsByKey
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One extension's first main-page section, as a rail in the section. */
private data class ExtensionRail(
    val provider: ExtensionProviderInfo,
    val label: String,
    val sectionName: String,
    val horizontalImages: Boolean,
    val items: List<ExtensionSearchItem>,
)

/**
 * The extensions section: every enabled extension that declares a
 * main page gets its rail here, with «عرض الكل» opening its full
 * browse page. Home stays TMDB and MAL only. The grid/wide choice
 * is the shared one search uses.
 */
@Composable
fun ExtensionsHomeScreen(
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onOpenWork: (
        parentId: String,
        mediaType: String,
        title: String,
        poster: String,
    ) -> Unit,
    onSeeAll: (providerName: String, label: String) -> Unit,
    onOpenManagement: () -> Unit,
) {
    val context = LocalContext.current
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()
    val installed by ExtensionHost.installed.collectAsStateWithLifecycle()
    val loadFinished by ExtensionHost.loadFinished.collectAsStateWithLifecycle()
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val (wide, setWide) = rememberWideListMode()

    val mainPageProviders = remember(providers) {
        providers.filter { it.hasMainPage && it.mainPage.isNotEmpty() }
    }
    // One slot per provider, in provider order: a rail appears the
    // moment its own extension answers instead of waiting for the
    // slowest one, and the order never shuffles under the reader.
    var railSlots by remember {
        mutableStateOf<List<ExtensionRail?>>(emptyList())
    }
    var railsSettled by remember { mutableStateOf(false) }
    var railsRetry by remember { mutableIntStateOf(0) }
    val providersKey = mainPageProviders.joinToString(",") { it.providerName }
    LaunchedEffect(providersKey, railsRetry) {
        if (mainPageProviders.isEmpty()) {
            railSlots = emptyList()
            railsSettled = true
            return@LaunchedEffect
        }
        railsSettled = false
        railSlots = List(mainPageProviders.size) { null }
        val manager = ExtensionHost.manager(context)
        coroutineScope {
            mainPageProviders.mapIndexed { index, provider ->
                launch {
                    val result = withTimeoutOrNull(20_000L) {
                        manager.getMainPage(provider.providerName, provider.mainPage.first())
                    }?.getOrNull()
                    val section = result?.sections
                        ?.firstOrNull { it.items.isNotEmpty() }
                        ?: return@launch
                    val rail = ExtensionRail(
                        provider = provider,
                        label = ExtensionHost.labelFor(provider, providers, installed),
                        sectionName = section.name,
                        horizontalImages = section.horizontalImages,
                        items = section.items.take(20),
                    )
                    railSlots = railSlots.mapIndexed { slot, existing ->
                        if (slot == index) rail else existing
                    }
                }
            }.joinAll()
        }
        railsSettled = true
    }
    val rails = railSlots.filterNotNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                top = FloatingControlsHeight + 8.dp,
                bottom = 110.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (mainPageProviders.isNotEmpty()) {
                item(key = "extension-chips") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsByKey(mainPageProviders, id = { it.providerName }) { provider ->
                            val label = ExtensionHost.labelFor(provider, providers, installed)
                            AriaChip(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                onClick = { onSeeAll(provider.providerName, label) }
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(
                                        horizontal = 14.dp, vertical = 6.dp
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            when {
                rails.isNotEmpty() -> {
                    rails.forEach { rail ->
                        item(key = "rail-${rail.provider.providerName}") {
                            key(rail.provider.providerName) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (rail.sectionName.isBlank()) {
                                                rail.label
                                            } else {
                                                "${rail.label} • ${rail.sectionName}"
                                            },
                                            style = MaterialTheme.typography.titleMedium
                                                .copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AriaTextButton(
                                            onClick = {
                                                onSeeAll(rail.provider.providerName, rail.label)
                                            }
                                        ) {
                                            Text(
                                                "عرض الكل",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                    if (wide) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            rail.items.take(5).forEach { item ->
                                                key(item.url) {
                                                    ExtensionWideRow(
                                                        item = item,
                                                        providerName = rail.provider.providerName,
                                                        label = rail.label,
                                                        horizontalImages = rail.horizontalImages,
                                                        viewModel = viewModel,
                                                        watchlistItems = watchlistItems,
                                                        onOpenWork = onOpenWork
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        LazyRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(horizontal = 20.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            itemsByKey(rail.items, id = { it.url }) { item ->
                                                ExtensionPosterCard(
                                                    item = item,
                                                    providerName = rail.provider.providerName,
                                                    label = rail.label,
                                                    horizontalImages = rail.horizontalImages,
                                                    viewModel = viewModel,
                                                    watchlistItems = watchlistItems,
                                                    onOpenWork = onOpenWork,
                                                    railCard = true
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(20.dp))
                                }
                            }
                        }
                    }
                    if (!railsSettled) {
                        item(key = "rails-loading-more") {
                            Column(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                SkeletonBlock(height = 24.dp, cornerRadius = 6.dp)
                                SkeletonBlock(height = 175.dp, cornerRadius = 16.dp)
                            }
                        }
                    }
                }
                !loadFinished || !railsSettled -> {
                    item(key = "rails-loading") {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            repeat(2) {
                                SkeletonBlock(height = 24.dp, cornerRadius = 6.dp)
                                SkeletonBlock(height = 175.dp, cornerRadius = 16.dp)
                            }
                        }
                    }
                }
                else -> {
                    item(key = "rails-empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (installed.isEmpty()) {
                                    "لا توجد إضافات مثبتة بعد"
                                } else {
                                    "لا توجد عروض من الإضافات الآن"
                                },
                                style = MaterialTheme.typography.titleMedium
                                    .copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "ثبّت إضافة من إدارة الإضافات، وستظهر عروضها هنا " +
                                    "في قسمها الخاص بدل الصفحة الرئيسية.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = 0.65f),
                                textAlign = TextAlign.Center
                            )
                            if (mainPageProviders.isNotEmpty()) {
                                // Providers exist but every rail came
                                // back empty or failed: another try,
                                // not only the management page.
                                AriaOutlinedButton(
                                    onClick = { railsRetry++ },
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("إعادة المحاولة")
                                }
                            }
                            AriaOutlinedButton(
                                onClick = onOpenManagement,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("إدارة الإضافات")
                            }
                        }
                    }
                }
            }
        }

        FloatingScreenControls(title = "الإضافات", onBack = onBackClick) {
            Spacer(modifier = Modifier.weight(1f))
            WideListModeToggle(wide = wide, onChange = setWide)
        }
    }
}

/**
 * One declared main-page section on the browse page, with its pages.
 * [index] is its identity: two declared sections can carry the same
 * name and data, so keys and load-more match by index, never by the
 * declared value.
 */
private data class BrowseSection(
    val index: Int,
    val declared: MainPageSection,
    val name: String,
    val horizontalImages: Boolean,
    val items: List<ExtensionSearchItem>,
    val page: Int,
    val hasNext: Boolean,
    val loadingMore: Boolean = false,
    val failed: Boolean = false,
    val loadMoreFailed: Boolean = false,
)

/**
 * «عرض الكل» for one extension: every main-page section it declares,
 * expanded, in the shared grid or wide choice. A landscape poster
 * the section declares shows 16:9 in wide mode; a portrait one
 * stays a portrait thumb beside its details.
 */
@Composable
fun ExtensionBrowseScreen(
    providerName: String,
    label: String,
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onOpenWork: (
        parentId: String,
        mediaType: String,
        title: String,
        poster: String,
    ) -> Unit,
) {
    val context = LocalContext.current
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()
    // Collected as state and keyed into the effect below: reading
    // the flow's value once left a missing provider on the skeleton
    // forever when startup loading finished after this page opened.
    val loadFinished by ExtensionHost.loadFinished.collectAsStateWithLifecycle()
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val (wide, setWide) = rememberWideListMode()
    val scope = rememberCoroutineScope()

    val provider = providers.firstOrNull { it.providerName == providerName }
    var sections by remember(providerName) {
        mutableStateOf<List<BrowseSection>>(emptyList())
    }
    var settled by remember(providerName) { mutableStateOf(false) }
    var retryTrigger by remember(providerName) { mutableIntStateOf(0) }

    LaunchedEffect(
        providerName, provider?.mainPage, loadFinished, retryTrigger
    ) {
        val declared = provider?.mainPage.orEmpty()
        if (declared.isEmpty()) {
            if (loadFinished) settled = true
            return@LaunchedEffect
        }
        settled = false
        val manager = ExtensionHost.manager(context)
        // Slots first, in declared order: each section shows as soon
        // as it answers, without waiting for the slowest section.
        sections = declared.mapIndexed { index, section ->
            BrowseSection(
                index = index,
                declared = section,
                name = section.name,
                horizontalImages = section.horizontalImages,
                items = emptyList(),
                page = 1,
                hasNext = false,
            )
        }
        coroutineScope {
            declared.mapIndexed { index, section ->
                launch {
                    val result = withTimeoutOrNull(25_000L) {
                        manager.getMainPage(providerName, section, page = 1)
                    }?.getOrNull()
                    val first = result?.sections
                        ?.firstOrNull { it.items.isNotEmpty() }
                    val loaded = BrowseSection(
                        index = index,
                        declared = section,
                        name = first?.name?.ifBlank { section.name } ?: section.name,
                        horizontalImages = first?.horizontalImages
                            ?: section.horizontalImages,
                        items = first?.items.orEmpty(),
                        page = 1,
                        hasNext = result?.hasNext == true && first != null,
                        failed = result == null,
                    )
                    sections = sections.mapIndexed { slot, existing ->
                        if (slot == index) loaded else existing
                    }
                }
            }.joinAll()
        }
        settled = true
    }

    fun loadMore(section: BrowseSection) {
        // Matched by index: another section may declare the same
        // name and data, and its pages are not this one's.
        val current = sections.getOrNull(section.index) ?: return
        if (current.loadingMore || !current.hasNext) return
        sections = sections.mapIndexed { slot, existing ->
            if (slot == section.index) {
                existing.copy(loadingMore = true, loadMoreFailed = false)
            } else {
                existing
            }
        }
        scope.launch {
            val manager = ExtensionHost.manager(context)
            val nextPage = current.page + 1
            val result = withTimeoutOrNull(25_000L) {
                manager.getMainPage(providerName, current.declared, page = nextPage)
            }?.getOrNull()
            val more = result?.sections
                ?.firstOrNull { it.items.isNotEmpty() }?.items.orEmpty()
            sections = sections.mapIndexed { slot, existing ->
                if (slot != section.index) {
                    existing
                } else if (result == null) {
                    // The failure is shown above the button and the
                    // button stays for another try; the page does
                    // not advance and nothing vanishes silently.
                    existing.copy(loadingMore = false, loadMoreFailed = true)
                } else {
                    val known = existing.items.map { it.url }.toSet()
                    existing.copy(
                        items = existing.items + more.filter { it.url !in known },
                        page = if (more.isEmpty()) existing.page else nextPage,
                        hasNext = result.hasNext && more.isNotEmpty(),
                        loadingMore = false,
                        loadMoreFailed = false,
                    )
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val visible = sections.filter { it.items.isNotEmpty() }
        when {
            visible.isNotEmpty() && wide -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp,
                        top = FloatingControlsHeight + 8.dp, bottom = 32.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    visible.forEach { section ->
                        item(key = "head-${section.index}") {
                            BrowseSectionTitle(section.name)
                        }
                        itemsByKey(
                            section.items,
                            id = { "${section.index}|${it.url}" }
                        ) { item ->
                            ExtensionWideRow(
                                item = item,
                                providerName = providerName,
                                label = label,
                                horizontalImages = section.horizontalImages,
                                viewModel = viewModel,
                                watchlistItems = watchlistItems,
                                onOpenWork = onOpenWork
                            )
                        }
                        if (section.hasNext) {
                            item(key = "more-${section.index}") {
                                LoadMoreButton(section.loadingMore, section.loadMoreFailed) {
                                    loadMore(section)
                                }
                            }
                        }
                    }
                }
            }
            visible.isNotEmpty() -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp,
                        top = FloatingControlsHeight + 8.dp, bottom = 32.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    visible.forEach { section ->
                        item(
                            key = "head-${section.index}",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            BrowseSectionTitle(section.name)
                        }
                        itemsByKey(
                            section.items,
                            id = { "${section.index}|${it.url}" }
                        ) { item ->
                            ExtensionPosterCard(
                                item = item,
                                providerName = providerName,
                                label = label,
                                horizontalImages = section.horizontalImages,
                                viewModel = viewModel,
                                watchlistItems = watchlistItems,
                                onOpenWork = onOpenWork,
                                railCard = false
                            )
                        }
                        if (section.hasNext) {
                            item(
                                key = "more-${section.index}",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                LoadMoreButton(section.loadingMore, section.loadMoreFailed) {
                                    loadMore(section)
                                }
                            }
                        }
                    }
                }
            }
            !settled -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(
                            start = 20.dp, end = 20.dp,
                            top = FloatingControlsHeight + 8.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SkeletonBlock(height = 24.dp, cornerRadius = 6.dp)
                    SkeletonBlock(height = 220.dp, cornerRadius = 16.dp)
                    SkeletonBlock(height = 220.dp, cornerRadius = 16.dp)
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "لا توجد عروض من $label الآن",
                        style = MaterialTheme.typography.titleMedium
                            .copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "قد تكون الإضافة متوقفة أو لا تعلن صفحة رئيسية. " +
                            "جرّب بحثها من منتقي البحث.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center
                    )
                    if (provider != null) {
                        Spacer(modifier = Modifier.height(16.dp))
                        AriaOutlinedButton(
                            onClick = { retryTrigger++ },
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("إعادة المحاولة")
                        }
                    }
                }
            }
        }

        FloatingScreenControls(title = label, onBack = onBackClick) {
            Spacer(modifier = Modifier.weight(1f))
            WideListModeToggle(wide = wide, onChange = setWide)
        }
    }
}

@Composable
private fun BrowseSectionTitle(name: String) {
    if (name.isBlank()) return
    Text(
        text = name,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun LoadMoreButton(
    loading: Boolean,
    failed: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (failed) {
            Text(
                text = "تعذّر تحميل المزيد من العروض، حاول مرة أخرى.",
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        AriaOutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(
                text = if (loading) "جارٍ التحميل…" else "عرض المزيد",
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** Everything one extension item needs to open, save and share. */
private class ExtensionItemActions(
    val parentId: String,
    val mediaType: String,
    val saveRef: () -> Unit,
    val open: () -> Unit,
    val share: () -> Unit,
)

@Composable
private fun rememberExtensionItemActions(
    item: ExtensionSearchItem,
    providerName: String,
    label: String,
    viewModel: MovieViewModel,
    onOpenWork: (String, String, String, String) -> Unit,
): ExtensionItemActions {
    val context = LocalContext.current
    val itemProvider = item.apiName.ifBlank { providerName }
    val parentId = ExtensionHost.parentIdFor(itemProvider, item.url)
    val mediaType = if (item.type == "Movie" || item.type == "AnimeMovie") {
        "movie"
    } else {
        "tv"
    }
    fun saveRef() {
        com.aria.stream.data.local.WorkRefStore.putAsync(
            context,
            com.aria.stream.data.local.WorkRefEntity(
                parentId = parentId,
                kind = "extension",
                providerName = itemProvider,
                detailUrl = item.url,
                title = item.name,
                posterUrl = item.posterUrl.orEmpty(),
                mediaType = mediaType,
                extensionLabel = label,
            )
        )
    }
    return ExtensionItemActions(
        parentId = parentId,
        mediaType = mediaType,
        saveRef = ::saveRef,
        open = {
            saveRef()
            viewModel.recordRecentView(
                RecentViewedItem(
                    id = parentId,
                    title = item.name,
                    posterPath = item.posterUrl.orEmpty(),
                    mediaType = mediaType,
                    year = item.year?.toString().orEmpty(),
                    rating = item.score ?: 0.0,
                    isMovieBox = false
                )
            )
            onOpenWork(parentId, mediaType, item.name, item.posterUrl.orEmpty())
        },
        share = {
            saveRef()
            shareShowUrl(
                context,
                item.name,
                com.aria.stream.utils.ShareLinks
                    .extensionUrl(itemProvider, item.url, item.name) +
                    "\n" + item.url
            )
        }
    )
}

@Composable
private fun ExtensionPosterCard(
    item: ExtensionSearchItem,
    providerName: String,
    label: String,
    horizontalImages: Boolean,
    viewModel: MovieViewModel,
    watchlistItems: List<WatchlistEntity>,
    onOpenWork: (String, String, String, String) -> Unit,
    railCard: Boolean,
) {
    val actions = rememberExtensionItemActions(
        item, providerName, label, viewModel, onOpenWork
    )
    PosterCard(
        title = item.name,
        posterRaw = item.posterUrl.orEmpty(),
        rating = item.score ?: 0.0,
        subtitle = listOfNotNull(
            item.year?.toString(),
            extensionTypeLabel(item.type)
        ).joinToString(" • "),
        cardWidth = if (railCard) {
            if (horizontalImages) 200.dp else 120.dp
        } else {
            null
        },
        posterHeight = if (railCard) {
            if (horizontalImages) 112.dp else 175.dp
        } else {
            null
        },
        aspectRatio = if (horizontalImages && !railCard) 16f / 9f else 0.71f,
        isInMyList = watchlistItems.any { it.id == actions.parentId },
        onToggleMyList = {
            actions.saveRef()
            viewModel.toggleWatchlist(
                actions.parentId, item.name,
                item.posterUrl.orEmpty(),
                actions.mediaType, item.score ?: 0.0
            )
        },
        onShare = actions.share,
        badges = {
            extensionBadgeLabel(item)?.let { PosterLabelBadge(it) }
        },
        onClick = actions.open
    )
}

@Composable
private fun ExtensionWideRow(
    item: ExtensionSearchItem,
    providerName: String,
    label: String,
    horizontalImages: Boolean,
    viewModel: MovieViewModel,
    watchlistItems: List<WatchlistEntity>,
    onOpenWork: (String, String, String, String) -> Unit,
) {
    val actions = rememberExtensionItemActions(
        item, providerName, label, viewModel, onOpenWork
    )
    val episodes = item.episodeCounts.values.maxOrNull()
    WideShowRow(
        title = item.name,
        posterRaw = item.posterUrl.orEmpty(),
        landscapeRaw = if (horizontalImages) item.posterUrl.orEmpty() else "",
        rating = item.score ?: 0.0,
        meta = listOf(
            listOfNotNull(
                extensionTypeLabel(item.type),
                item.year?.toString(),
                episodes?.takeIf { it > 0 }?.let { ArabicPlural.episodes(it) },
                item.quality?.takeIf { it.isNotBlank() },
            ).joinToString(" • "),
            listOfNotNull(
                label.takeIf { it.isNotBlank() }?.let { "من $it" },
                item.dubStatus.takeIf { it.isNotEmpty() }
                    ?.joinToString("، "),
            ).joinToString(" • "),
        ),
        isInMyList = watchlistItems.any { it.id == actions.parentId },
        onToggleMyList = {
            actions.saveRef()
            viewModel.toggleWatchlist(
                actions.parentId, item.name,
                item.posterUrl.orEmpty(),
                actions.mediaType, item.score ?: 0.0
            )
        },
        onShare = actions.share,
        badges = {
            extensionBadgeLabel(item)?.let { PosterLabelBadge(it) }
        },
        onClick = actions.open
    )
}
