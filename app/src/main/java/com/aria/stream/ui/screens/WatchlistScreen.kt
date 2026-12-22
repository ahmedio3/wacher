package com.aria.stream.ui.screens

import com.aria.stream.ui.components.rememberSettledEmpty

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.aria.stream.ui.components.AriaItemFadeOutSpec
import com.aria.stream.ui.components.AriaItemPlacementSpec
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.SwipeToDelete
import com.aria.stream.ui.components.WatchlistPosterCard
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.itemsByKey
import androidx.compose.foundation.layout.statusBarsPadding
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    viewModel: MovieViewModel,
    onBackClick: (() -> Unit)? = null,
    onNavigateToDetails: (Int, String) -> Unit,
    onNavigateToMovieBoxDetails: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val items by viewModel.watchlist.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }
    val settledEmpty = rememberSettledEmpty(items.isEmpty())

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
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
                            text = "قائمتك فارغة حالياً",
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
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsByKey(items, id = { it.id }) { item ->
                        SwipeToDelete(
                            onDelete = { viewModel.deleteFromWatchlist(item.id) },
                            cornerRadius = 18.dp,
                            modifier = Modifier.animateItem(
                                placementSpec = AriaItemPlacementSpec,
                                fadeOutSpec = AriaItemFadeOutSpec
                            )
                        ) {
                        WatchlistPosterCard(
                            item = item,
                            onClick = {
                                if (item.id.startsWith("mb_")) {
                                    onNavigateToMovieBoxDetails(
                                        item.id.removePrefix("mb_"),
                                        item.mediaType,
                                        item.title,
                                        item.posterPath
                                    )
                                } else {
                                    onNavigateToDetails(item.id.toIntOrNull() ?: 0, item.mediaType)
                                }
                            },
                            onRemove = { viewModel.deleteFromWatchlist(item.id) },
                            isInMyList = true,
                            onToggleMyList = { viewModel.deleteFromWatchlist(item.id) },
                            onShare = {
                                pendingShare = PendingShare(item.title, item.id, item.mediaType)
                            }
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
