package com.aria.stream.ui.screens

import com.aria.stream.ui.components.rememberSettledEmpty

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.app.Application
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.aria.stream.ui.components.AriaItemFadeOutSpec
import com.aria.stream.ui.components.AriaItemPlacementSpec
import com.aria.stream.ui.components.SwipeToDelete
import com.aria.stream.ui.components.downloads.subtitleIndexOf
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.downloads.*
import com.aria.stream.ui.viewmodel.MovieViewModel
import java.io.File
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.navigation.AriaSegmented
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    viewModel: MovieViewModel,
    onNavigateToPlayer: (String, String, String) -> Unit,
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val downloads by viewModel.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    // Built once for the whole list so no row re-scans the subtitle table.
    val subtitleDownloads by viewModel.subtitleDownloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val subtitleIndex = remember(subtitleDownloads) { subtitleIndexOf(subtitleDownloads) }

    // Files can be gone while the app runs (cleared storage, restored backup):
    // re-check the completed rows each time this screen opens. Only rows whose
    // file vanished are written, so the list is not reloaded.
    LaunchedEffect(Unit) {
        viewModel.verifyCompletedFiles()
    }

    // Active segment tab: 0 for Series, 1 for Movies, 2 for Local
    // Survives the system killing the process: the screen comes back on the same
    // tab instead of jumping to the first one.
    var activeSegmentTab by rememberSaveable { mutableStateOf(0) }
    // Grouping series downloads by family name/id
    val tvShowDownloads = downloads.filter { it.mediaType == "tv" }
    val playlistGroups = tvShowDownloads.groupBy { it.mediaId }
    val seriesPlaylists = playlistGroups.filter { it.value.isNotEmpty() }

    // Movies are kept individual
    val individualDownloads = downloads.filter { it.mediaType == "movie" }
    val settledEmpty = rememberSettledEmpty(downloads.isEmpty())

    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            // The re-check is local and quick; the spinner just confirms
            // the pull landed.
            kotlinx.coroutines.delay(700)
            refreshing = false
        }
    }
    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                viewModel.verifyCompletedFiles()
            },
            state = pullState,
            indicator = {
                androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 124.dp),
                    containerColor = MaterialTheme.colorScheme.surface,
                    color = MaterialTheme.colorScheme.primary
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = FloatingControlsHeight + 54.dp)
            ) {

                // RENDER SELECTED SECTION
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        targetState = activeSegmentTab,
                        transitionSpec = {
                            val forward = targetState > initialState
                            val dir = if (forward) -1 else 1
                            (slideInHorizontally(
                                animationSpec = tween(250),
                                initialOffsetX = { full -> dir * full / 6 }
                            ) + fadeIn(tween(250))) togetherWith
                                (slideOutHorizontally(
                                    animationSpec = tween(250),
                                    targetOffsetX = { full -> -dir * full / 6 }
                                ) + fadeOut(tween(200)))
                        },
                        label = "downloads_tab"
                    ) { currentTab ->
                    when (currentTab) {
                        0 -> {
                            // SERIES PLAYLISTS
                            if (seriesPlaylists.isEmpty() && (settledEmpty || individualDownloads.isNotEmpty())) {
                                EmptyDownloadsView(message = "لا توجد مسلسلات منزلة بعد. قم بتنزيل حلقات أي مسلسل لتنظيمها وعرضها هنا.")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsByKey(seriesPlaylists.keys.toList(), id = { it }) { mediaId ->
                                        val playlistEpisodes = playlistGroups[mediaId] ?: emptyList()
                                        val parentTitle = playlistEpisodes.firstOrNull()?.title?.substringBefore(" - ") ?: "مسلسل"
                                        val posterPath = playlistEpisodes.firstOrNull { it.posterPath.isNotBlank() }?.posterPath ?: ""
                                        val completedCount = playlistEpisodes.count { it.status == "completed" }
                                        val downloadingCount = playlistEpisodes.size - completedCount

                                        // Deleting a whole series always takes the
                                        // explicit tap on the revealed action, never
                                        // a full swipe.
                                        SwipeToDelete(
                                            onDelete = {
                                                playlistEpisodes.forEach { episode ->
                                                    viewModel.deleteDownload(episode.id)
                                                }
                                            },
                                            cornerRadius = 20.dp,
                                            fullSwipe = false,
                                            modifier = Modifier.animateItem(
                                                placementSpec = AriaItemPlacementSpec,
                                                fadeOutSpec = AriaItemFadeOutSpec
                                            )
                                        ) {
                                            PlaylistFolderCard(
                                                seriesTitle = parentTitle,
                                                posterPath = posterPath,
                                                completedCount = completedCount,
                                                downloadingCount = downloadingCount,
                                                onClick = {
                                                    navController.navigate("series_downloads/$mediaId")
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            // MOVIE FILES
                            if (individualDownloads.isEmpty() && (settledEmpty || seriesPlaylists.isNotEmpty())) {
                                EmptyDownloadsView(message = "لا توجد أفلام أو تنزيلات فردية بعد.")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsByKey(individualDownloads, id = { it.id }) { item ->
                                        SwipeToDelete(
                                            onDelete = { viewModel.deleteDownload(item.id) },
                                            cornerRadius = 16.dp,
                                            modifier = Modifier.animateItem(
                                                placementSpec = AriaItemPlacementSpec,
                                                fadeOutSpec = AriaItemFadeOutSpec
                                            )
                                        ) {
                                            DownloadItemRow(
                                                item = item,
                                                viewModel = viewModel,
                                                subtitleIndex = subtitleIndex,
                                                onPlayClick = { path ->
                                                    if (path != null) {
                                                        onNavigateToPlayer(item.id, item.title, path)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        2 -> {
                            // LOCAL FILES from device storage
                            LocalFilesTab(
                                context = context,
                                onNavigateToPlayer = onNavigateToPlayer
                            )
                        }
                    }
                    }
                }

                // Storage location subtle iOS footnote (replacing the previous clunky card)
                if (activeSegmentTab != 2) {
                    val exactPath = remember(context) {
                        File(context.filesDir, "downloads").absolutePath
                    }
                    Text(
                        text = "مسار الحفظ: $exactPath",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }

            // Floating header + segmented, detail-page style: nothing solid
            // on top, the lists scroll underneath.
            Column(modifier = Modifier.align(Alignment.TopCenter)) {
                FloatingScreenControls(title = "التنزيلات دون اتصال")
                AriaSegmented(
                    options = listOf(
                        "المسلسلات (${seriesPlaylists.size})",
                        "الأفلام (${individualDownloads.size})",
                        "محلي"
                    ),
                    selected = activeSegmentTab,
                    onSelect = { activeSegmentTab = it },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
        }
    }
}
