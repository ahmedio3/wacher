package com.aria.stream.ui.screens

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.rememberPressState

import com.aria.stream.ui.components.pressFeedback

import com.aria.stream.ui.components.floatingMaterial

import com.aria.stream.ui.components.PressTier

import com.aria.stream.ui.components.EmptyState

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.SubtitleDownloadEntity
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.AppMenuPopup
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.viewmodel.MovieViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.aria.stream.utils.itemsByKey
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Color

/** One title in the list, with every subtitle downloaded for it. */
data class SubtitleWork(
    val key: String,
    val title: String,
    val mediaType: String,
    val posterPath: String,
    val items: List<SubtitleDownloadEntity>
) {
    val lastDownloadedAt: Long get() = items.maxOfOrNull { it.downloadedAt } ?: 0L
}

/** "Breaking Bad S1E3" is one title here, so the episode suffix is stripped. */
private val episodeSuffix = Regex("\\s*S\\d+E\\d+$", RegexOption.IGNORE_CASE)

fun groupSubtitlesByWork(list: List<SubtitleDownloadEntity>): List<SubtitleWork> =
    list.groupBy { "${it.mediaType}-${it.tmdbId}" }
        .map { (key, items) ->
            SubtitleWork(
                key = key,
                title = items.first().title.replace(episodeSuffix, "").ifBlank { items.first().title },
                mediaType = items.first().mediaType,
                posterPath = items.first().posterPath,
                items = items.sortedWith(compareBy({ it.season }, { it.episode }, { it.downloadedAt }))
            )
        }
        .sortedByDescending { it.lastDownloadedAt }

// Arabic month names with Latin digits: the Arabic-Indic digits reorder badly
// next to the RTL text, and a date is easier to read straight.
private val dateLocale: Locale = Locale.forLanguageTag("ar-EG-u-nu-latn")

private fun dayFormat(): SimpleDateFormat = SimpleDateFormat("d MMM yyyy", dateLocale)

private fun timeFormat(): SimpleDateFormat = SimpleDateFormat("d MMM • HH:mm", dateLocale)

@Composable
fun SubtitleDownloadsScreen(
    viewModel: MovieViewModel,
    onBackClick: () -> Unit
) {
    val batches by viewModel.subtitleBatchGroups.collectAsStateWithLifecycle(initialValue = emptyList())
    val works = remember(batches) { groupSubtitlesByWork(batches.flatMap { it.items }) }
    val totalSubtitles = remember(works) { works.sumOf { it.items.size } }
    var expandedKey by remember { mutableStateOf<String?>(null) }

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
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val (backInteraction, backPressed) = rememberPressState()
                IconButton(
                    interactionSource = backInteraction,
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(40.dp)
                        .pressFeedback(backPressed, PressTier.Small)
                        .floatingMaterial(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            borderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        )
                        .touchTargetAtLeast(44.dp)
                ) {
                    Icon(
                        imageVector = AriaIcons.ChevronRight,
                        contentDescription = "رجوع",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "الترجمات المنزلة",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (totalSubtitles > 0) {
                        Text(
                            text = "${works.size} عمل • $totalSubtitles ترجمة",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                    }
                }
            }

            if (works.isEmpty()) {
                EmptySubtitles()
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsByKey(works, id = { it.key }) { work ->
                        SubtitleWorkCard(
                            work = work,
                            expanded = expandedKey == work.key,
                            onToggle = {
                                expandedKey = if (expandedKey == work.key) null else work.key
                            },
                            onDeleteWork = {
                                work.items.forEach { viewModel.deleteSubtitleDownload(it.id) }
                                if (expandedKey == work.key) expandedKey = null
                            },
                            onDeleteOne = { item -> viewModel.deleteSubtitleDownload(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySubtitles() {
    EmptyState(message = "لا توجد ترجمات محملة بعد.")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SubtitleWorkCard(
    work: SubtitleWork,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDeleteWork: () -> Unit,
    onDeleteOne: (SubtitleDownloadEntity) -> Unit,
    /** When set, tapping a row picks that subtitle (the player does this). */
    onSelect: ((SubtitleDownloadEntity) -> Unit)? = null,
    activeFilePath: String? = null
) {
    val context = LocalContext.current
    var showCardMenu by remember { mutableStateOf(false) }
    var menuItem by remember { mutableStateOf<SubtitleDownloadEntity?>(null) }
    val count = work.items.size
    val lastDate = remember(work) {
        if (work.lastDownloadedAt > 0L) dayFormat().format(Date(work.lastDownloadedAt)) else ""
    }

    Box {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggle,
                    onLongClick = { showCardMenu = true }
                )
                .animateContentSize()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                text = work.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (lastDate.isEmpty()) "$count ترجمة" else "$count ترجمة • آخر إضافة $lastDate",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                val episodes = if (work.mediaType == "tv") {
                    work.items.groupBy { it.season to it.episode }.toList()
                        .sortedWith(compareBy({ it.first.first }, { it.first.second }))
                } else {
                    listOf((0 to 0) to work.items)
                }
                episodes.forEachIndexed { index, (episode, rows) ->
                    if (work.mediaType == "tv") {
                        if (index > 0) {
                            // A thin line between episodes: each one reads as its own
                            // row instead of the whole list running together.
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                        Text(
                            text = "الموسم ${episode.first} • الحلقة ${episode.second}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                        )
                    }
                    rows.forEach { item ->
                        SubtitleLine(
                            item = item,
                            isActive = activeFilePath != null && item.localFilePath == activeFilePath,
                            onSelect = onSelect,
                            onLongPress = { menuItem = item }
                        )
                    }
                }
            }
        }

        AppMenuPopup(
            expanded = showCardMenu,
            onDismiss = { showCardMenu = false },
            items = listOf(
                AppMenuItem(
                    label = "حذف",
                    icon = Icons.Outlined.Delete,
                    onClick = {
                        showCardMenu = false
                        onDeleteWork()
                    },
                    destructive = true
                )
            )
        )

        AppMenuPopup(
            expanded = menuItem != null,
            onDismiss = { menuItem = null },
            items = listOf(
                AppMenuItem(
                    label = "حذف",
                    icon = Icons.Outlined.Delete,
                    onClick = {
                        menuItem?.let { onDeleteOne(it) }
                        menuItem = null
                    },
                    destructive = true
                ),
                AppMenuItem(
                    label = "مشاركة",
                    icon = Icons.Outlined.Share,
                    onClick = {
                        menuItem?.let { shareSubtitle(context, it) }
                        menuItem = null
                    }
                )
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SubtitleLine(
    item: SubtitleDownloadEntity,
    onLongPress: () -> Unit,
    isActive: Boolean = false,
    onSelect: ((SubtitleDownloadEntity) -> Unit)? = null
) {
    val whenText = remember(item.downloadedAt) {
        if (item.downloadedAt > 0L) timeFormat().format(Date(item.downloadedAt)) else ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                else Color.Transparent
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onSelect?.invoke(item) },
                onLongClick = onLongPress
            )
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Named by source, not by language: every subtitle here is Arabic, so the
        // language said nothing while the source says where it came from.
        Text(
            text = item.source.ifBlank { item.language },
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = whenText,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Hands the subtitle file to another app through the app's own file provider. */
private fun shareSubtitle(context: android.content.Context, item: SubtitleDownloadEntity) {
    try {
        val file = File(item.localFilePath)
        if (!file.exists()) {
            Toast.makeText(context, "ملف الترجمة غير موجود", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.subtitlefiles",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${item.title} - ${item.language}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "مشاركة الترجمة"))
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException &&
            e !is kotlinx.coroutines.TimeoutCancellationException) throw e
        com.aria.stream.utils.CrashReporter.nonFatal(context, e, "share subtitle")
        Toast.makeText(context, "تعذّرت المشاركة", Toast.LENGTH_SHORT).show()
    }
}
