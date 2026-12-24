package com.aria.stream.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.SubtitleDownloadEntity
import com.aria.stream.ui.viewmodel.SubtitleBatchGroup
import com.aria.stream.utils.itemsByKey

/**
 * Browser that shows all downloaded subtitles grouped by batch.
 * Allows expanding/collapsing batch groups, setting a subtitle file as active,
 * and exporting/deleting individual or all items in a group.
 */
@Composable
fun DownloadedSubtitleBrowser(
    batchGroups: List<SubtitleBatchGroup>,
    viewType: SubtitleDownloadViewType = SubtitleDownloadViewType.DEFAULT,
    onDeleteFile: (SubtitleDownloadEntity) -> Unit,
    onSelectActive: ((SubtitleDownloadEntity) -> Unit)? = null,
    activeFilePath: String? = null
) {
    if (batchGroups.isEmpty()) {
        EmptyState(
            message = "قم بتنزيل الترجمات لأي فيلم أو حلقة من شاشة التفاصيل أو مشغّل الفيديو لتظهر هنا.",
            title = "لا توجد ترجمات محمّلة بعد",
            icon = AriaIcons.ClosedCaptions,
            iconSize = 36.dp
        )
        return
    }

    var expandedBatchId by remember { mutableStateOf<String?>(null) }
    var showBatchSheet by remember { mutableStateOf<SubtitleBatchGroup?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsByKey(batchGroups, id = { it.batchId }) { batchGroup ->
            val isActive = batchGroup.items.any { it.localFilePath == activeFilePath }

            SubtitleBatchCard(
                batchGroup = batchGroup,
                expanded = expandedBatchId == batchGroup.batchId,
                onToggle = {
                    expandedBatchId = if (expandedBatchId == batchGroup.batchId) null else batchGroup.batchId
                },
                onDeleteAll = {
                    batchGroup.items.forEach { onDeleteFile(it) }
                },
                onDeleteOne = { index ->
                    onDeleteFile(batchGroup.items[index])
                },
                onClickOne = if (onSelectActive != null) { index ->
                    onSelectActive(batchGroup.items[index])
                } else null
            )
        }
    }

    // Detail bottom sheet
    SubtitleBatchSheet(
        batchGroup = showBatchSheet,
        onDismiss = { showBatchSheet = null },
        onDeleteAll = {
            showBatchSheet?.items?.forEach { onDeleteFile(it) }
        },
        onDeleteOne = { index ->
            showBatchSheet?.items?.let { onDeleteFile(it[index]) }
        },
        onClickOne = if (onSelectActive != null) { index ->
            showBatchSheet?.items?.let { onSelectActive(it[index]) }
        } else null
    )
}

enum class SubtitleDownloadViewType {
    DEFAULT,
    PLAYER_SELECTION
}
