package com.aria.stream.ui.screens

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
import com.aria.stream.ui.components.detail.AppActionsMenu
import com.aria.stream.ui.components.detail.AppMenuAction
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

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    Icon(
                        imageVector = AriaIcons.ChevronRight,
                        contentDescription = "رجوع",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = "الصور المحفوظة",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (images.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "لا توجد صور محفوظة بعد",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "من صفحة تفاصيل أي فيلم أو مسلسل افتح قائمة النقاط في الأعلى ثم \"عرض البوستر\" أو \"عرض الغلاف\" واضغط زر الحفظ.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsByKey(images, id = { it.id }) { item ->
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedImageCard(
    item: SavedImageEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    // Long-press opens the shared menu with the delete action (no overlay button).
    var showMenu by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { showMenu = true }
            )
    ) {
        AsyncImage(
            model = File(item.localFilePath),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        AppActionsMenu(
            expanded = showMenu,
            onDismiss = { showMenu = false },
            actions = listOf(
                AppMenuAction("حذف الصورة", Icons.Outlined.Delete, onDelete)
            )
        )
    }
}
