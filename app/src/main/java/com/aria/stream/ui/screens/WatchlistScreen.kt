package com.aria.stream.ui.screens

import com.aria.stream.ui.components.rememberSettledEmpty

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.ui.components.AriaFilterChip
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.AriaMenuRow
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.StatusPickerSheet
import com.aria.stream.ui.components.WatchlistPosterCard
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.components.navigation.AriaSegmented
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.WorkKeys
import com.aria.stream.utils.itemsByKey
import com.aria.stream.utils.watchStatusLabel
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBarsPadding
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls

/**
 * "قائمتي", manageable (1.4.3): search inside the list, filter by status
 * (with a counter on each) and by type, sort it, and change a title's
 * status from its badge without opening its page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    viewModel: MovieViewModel,
    onBackClick: (() -> Unit)? = null,
    onNavigateToDetails: (Int, String) -> Unit,
    onNavigateToMovieBoxDetails: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    /** Opens any work's detail page from its parent id, whatever its origin. */
    onOpenWork: (parentId: String, mediaType: String, title: String, poster: String) -> Unit =
        { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val items by viewModel.watchlist.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }
    var statusTarget by remember { mutableStateOf<WatchlistEntity?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    val settledEmpty = rememberSettledEmpty(items.isEmpty())

    var query by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf(WatchlistFilter.ALL) }
    var typeFilter by rememberSaveable { mutableStateOf(WatchlistFilter.TYPE_ALL) }
    var sortName by rememberSaveable { mutableStateOf(WatchlistSort.NEWEST.name) }
    val sort = WatchlistSort.entries.firstOrNull { it.name == sortName } ?: WatchlistSort.NEWEST
    var sortMenuExpanded by remember { mutableStateOf(false) }

    fun removeWithUndo(item: WatchlistEntity) {
        viewModel.deleteFromWatchlist(item.id)
        snackbarScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "حُذف من قائمتك",
                actionLabel = "تراجع",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.restoreToWatchlist(item)
            }
        }
    }

    val counts = remember(items) { watchlistStatusCounts(items) }
    val visible = remember(items, query, statusFilter, typeFilter, sort) {
        filterWatchlist(items, query, statusFilter, typeFilter, sort)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = FloatingControlsHeight)
        ) {
            if (settledEmpty) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "قائمتك فارغة حاليًا",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "تصفح الأفلام أو المسلسلات واضغط على زر الحفظ لإضافتها إلى قائمتك الشخصية.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                // Search inside the list.
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("ابحث في قائمتك") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(50))
                                    .pressClickable { query = "" },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AriaIcons.Close,
                                    contentDescription = "مسح البحث",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )

                // Status filter, each chip carrying its counter.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WatchlistFilter.statuses.forEach { status ->
                        val label = if (status == WatchlistFilter.ALL) {
                            "الكل"
                        } else {
                            watchStatusLabel(status)
                        }
                        AriaFilterChip(
                            selected = statusFilter == status,
                            onClick = { statusFilter = status },
                            label = { Text("$label (${counts[status] ?: 0})") }
                        )
                    }
                }

                // Type filter and sort, on one row.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AriaSegmented(
                        options = listOf("الكل", "أفلام", "مسلسلات"),
                        selected = WatchlistFilter.types.indexOf(typeFilter).coerceAtLeast(0),
                        onSelect = { typeFilter = WatchlistFilter.types[it] },
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                .pressClickable { sortMenuExpanded = true }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = sort.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = AriaIcons.ChevronDown,
                                contentDescription = "ترتيب القائمة",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                            )
                        }
                        AriaMenu(
                            expanded = sortMenuExpanded,
                            onDismiss = { sortMenuExpanded = false }
                        ) {
                            WatchlistSort.entries.forEach { option ->
                                AriaMenuRow(
                                    label = option.label,
                                    icon = if (option == sort) AriaIcons.Checkmark else null,
                                    selected = option == sort,
                                    onClick = {
                                        sortName = option.name
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "يظهر ${visible.size} من ${items.size} • اضغط على شارة الحالة على أي عمل لتغييرها",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )

                if (visible.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "لا توجد أعمال مطابقة لبحثك أو لعامل التصفية الحالي.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 32.dp)
                            )
                            Text(
                                text = "مسح البحث والتصفية",
                                style = MaterialTheme.typography.bodyMedium
                                    .copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .pressClickable {
                                        query = ""
                                        statusFilter = WatchlistFilter.ALL
                                        typeFilter = WatchlistFilter.TYPE_ALL
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        itemsByKey(visible, id = { it.id }) { item ->
                            WatchlistPosterCard(
                                item = item,
                                onClick = {
                                    onOpenWork(item.id, item.mediaType, item.title, item.posterPath)
                                },
                                onRemove = { removeWithUndo(item) },
                                isInMyList = true,
                                onToggleMyList = { removeWithUndo(item) },
                                onShare = {
                                    when {
                                        item.id.startsWith("ext_mal") ->
                                            pendingShare = PendingShare(
                                                item.title,
                                                item.id.removePrefix("ext_mal"),
                                                "mal"
                                            )
                                        item.id.startsWith("ext_") ->
                                            com.aria.stream.ui.components
                                                .shareExtensionWork(
                                                    context, item.title, item.id
                                                )
                                        else -> pendingShare = PendingShare(
                                            item.title,
                                            WorkKeys.rawId(item.id).removePrefix("mb_"),
                                            item.mediaType
                                        )
                                    }
                                },
                                onStatusClick = { statusTarget = item }
                            )
                        }
                    }
                }
            }
        }

        FloatingScreenControls(
            title = "قائمتي",
            onBack = onBackClick,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }

    statusTarget?.let { item ->
        StatusPickerSheet(
            currentDefault = item.status,
            showDefaultOption = false,
            isTvSeries = item.mediaType == "tv",
            onDismiss = { statusTarget = null },
            onStatusSelected = { status ->
                viewModel.saveToWatchlistWithStatus(
                    item.id, item.title, item.posterPath, item.mediaType, item.rating, status
                )
                statusTarget = null
            }
        )
    }

    pendingShare?.let { shareItem ->
        ShowShareSheet(
            visible = true,
            title = shareItem.title,
            id = shareItem.id,
            mediaType = shareItem.mediaType,
            onDismiss = { pendingShare = null },
            onNativeShare = { url ->
                shareShowUrl(context, shareItem.title, url)
                pendingShare = null
            }
        )
    }
}
