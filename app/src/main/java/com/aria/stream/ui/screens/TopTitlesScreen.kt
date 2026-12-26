package com.aria.stream.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.TitleWatchStat
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.PressTier
import com.aria.stream.ui.components.ShowRow
import com.aria.stream.ui.components.floatingMaterial
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.utils.formatWatchDuration

/**
 * «أكثر الأعمال مشاهدة» on its own page, opened from «إحصائياتي».
 *
 * A long press on a work offers deleting it; «تحديد» starts multi-select
 * so any number can go at once. Deleting here removes the work from the
 * statistics and from the watch log, locally and on the account.
 */
@Composable
fun TopTitlesScreen(
    titles: List<TitleWatchStat>,
    onBackClick: () -> Unit,
    onOpenTitle: (mediaKey: String, mediaType: String, title: String, poster: String) -> Unit,
    onDeleteTitles: (Set<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDelete by remember { mutableStateOf<Set<String>?>(null) }

    fun exitSelection() {
        selecting = false
        selected = emptySet()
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
                .navigationBarsPadding()
                .padding(top = FloatingControlsHeight)
        ) {
            if (titles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "لا توجد أعمال مشاهدة بعد.",
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, top = 6.dp,
                    bottom = if (selecting) 96.dp else 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(titles, key = { it.mediaKey }) { title ->
                    val isSelected = title.mediaKey in selected
                    ShowRow(
                        title = title.title,
                        posterRaw = title.posterPath,
                        subtitle = buildString {
                            append(if (title.mediaType == "tv") "مسلسل" else "فيلم")
                            if (title.episodes > 0) {
                                append(" · ")
                                append(com.aria.stream.utils.ArabicPlural.episodes(title.episodes))
                            }
                        },
                        onClick = {
                            if (selecting) {
                                selected = if (isSelected) {
                                    selected - title.mediaKey
                                } else {
                                    selected + title.mediaKey
                                }
                            } else if (title.mediaKey.isNotBlank()) {
                                onOpenTitle(
                                    title.mediaKey, title.mediaType, title.title, title.posterPath
                                )
                            }
                        },
                        onLongClick = if (selecting) {
                            null
                        } else {
                            { pendingDelete = setOf(title.mediaKey) }
                        },
                        trailing = {
                            if (selecting) {
                                SelectionMark(selected = isSelected)
                            } else {
                                Text(
                                    text = formatWatchDuration(title.watchedMs),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                                )
                            }
                        }
                    )
                }
            }
        }

        FloatingScreenControls(
            title = "أكثر الأعمال مشاهدة",
            onBack = { if (selecting) exitSelection() else onBackClick() },
            modifier = Modifier.align(Alignment.TopCenter),
            actions = {
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .floatingMaterial(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surface,
                            borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                        .pressClickable(tier = PressTier.Small) {
                            if (selecting) exitSelection() else selecting = true
                        }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (selecting) "إلغاء" else "تحديد",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        )

        if (selecting) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .fillMaxWidth()
                    .floatingMaterial(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selected.isEmpty()) {
                        "اختر الأعمال المراد حذفها"
                    } else {
                        "المحدد: ${com.aria.stream.utils.ArabicPlural.works(selected.size)}"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .pressClickable(
                            tier = PressTier.Small,
                            enabled = selected.isNotEmpty()
                        ) { pendingDelete = selected }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = AriaIcons.Trash,
                        contentDescription = null,
                        tint = if (selected.isEmpty()) {
                            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = "حذف",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected.isEmpty()) {
                            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
            }
        }
    }

    pendingDelete?.let { keys ->
        val names = titles.filter { it.mediaKey in keys }.map { it.title }
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = if (keys.size == 1) "حذف هذا العمل؟" else "حذف الأعمال المحددة؟",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = buildString {
                        if (names.isNotEmpty()) {
                            append(names.take(3).joinToString("، "))
                            if (names.size > 3) append(" وغيرها")
                            append("\n\n")
                        }
                        append(
                            "سيُحذف نهائيًا من الإحصائيات وسجل المشاهدة، " +
                                "من هذا الجهاز ومن حسابك."
                        )
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                )
            },
            confirmButton = {
                AriaTextButton(onClick = {
                    onDeleteTitles(keys)
                    pendingDelete = null
                    exitSelection()
                }) {
                    Text(
                        text = "حذف",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                AriaTextButton(onClick = { pendingDelete = null }) {
                    Text(text = "إلغاء")
                }
            }
        )
    }
}

@Composable
private fun SelectionMark(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            )
            .border(
                width = 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = AriaIcons.Checkmark,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}
