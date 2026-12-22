package com.aria.stream.ui.screens

import com.aria.stream.ui.components.rememberSettledEmpty

import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.rememberPressState

import com.aria.stream.ui.components.pressFeedback

import com.aria.stream.ui.components.floatingMaterial

import com.aria.stream.ui.components.PressTier

import com.aria.stream.ui.components.EmptyState

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.SavedImageEntity
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.IosContextMenu
import com.aria.stream.ui.components.SwipeToDelete
import com.aria.stream.ui.components.rememberCardAnchor
import kotlinx.coroutines.launch
import java.io.File
import com.aria.stream.utils.itemsByKey

/**
 * Posters and backdrops saved from detail pages. Kept under Settings,
 * separate from video downloads so download logic stays untouched.
 */
@Composable
fun SavedImagesScreen(
    onBackClick: () -> Unit,
    onViewImage: (String, String, String, String) -> Unit
) {
    val context = LocalContext.current
    val db = remember { MovieDatabase.getDatabase(context) }
    val images by db.movieDao.getSavedImages().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val settledEmpty = rememberSettledEmpty(images.isEmpty())

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            modifier = Modifier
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
                EmptyState(
                    message = "من صفحة تفاصيل أي فيلم أو مسلسل افتح قائمة النقاط في الأعلى ثم \"عرض البوستر\" أو \"عرض الغلاف\" واضغط زر الحفظ.",
                    title = "لا توجد صور محفوظة بعد",
                    messageStyle = MaterialTheme.typography.bodyMedium,
                    messageColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    titleMessageSpacing = 8.dp
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsByKey(images, id = { it.id }) { item ->
                        SwipeToDelete(
                            onDelete = {
                                scope.launch {
                                    db.movieDao.deleteSavedImageById(item.id)
                                    File(item.localFilePath).delete()
                                    Toast.makeText(context, "تم حذف الصورة", Toast.LENGTH_SHORT).show()
                                }
                            },
                            cornerRadius = 12.dp,
                            modifier = Modifier.animateItem(
                                placementSpec = com.aria.stream.ui.components.AriaItemPlacementSpec,
                                fadeOutSpec = com.aria.stream.ui.components.AriaItemFadeOutSpec
                            )
                        ) {
                            SavedImageCard(
                                item = item,
                                onClick = {
                                    onViewImage(item.sourceUrl, item.title, item.kind, item.localFilePath)
                                },
                                onDelete = {
                                    scope.launch {
                                        db.movieDao.deleteSavedImageById(item.id)
                                        File(item.localFilePath).delete()
                                        Toast.makeText(context, "تم حذف الصورة", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
        FloatingScreenControls(
            title = "الصور المحفوظة",
            onBack = onBackClick,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedImageCard(
    item: SavedImageEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    // Long-press lifts the image into the iOS context menu (1.4.2).
    var showMenu by remember { mutableStateOf(false) }
    val haptics = rememberAriaHaptics()
    val anchor = rememberCardAnchor()
    Box(
        modifier = Modifier
            .aspectRatio(2f / 3f)
            .then(anchor.modifier())
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics(AriaHaptic.LongPress)
                    showMenu = true
                }
            )
    ) {
        AsyncImage(
            model = File(item.localFilePath),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
    IosContextMenu(
        expanded = showMenu,
        anchor = anchor,
        items = listOf(
            AppMenuItem("حذف الصورة", Icons.Outlined.Delete, onDelete, destructive = true)
        ),
        onDismiss = { showMenu = false },
        preview = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = File(item.localFilePath),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    )
}
