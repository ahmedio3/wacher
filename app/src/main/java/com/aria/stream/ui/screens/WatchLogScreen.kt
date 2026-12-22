package com.aria.stream.ui.screens

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.pressable

import com.aria.stream.ui.components.floatingMaterial

import com.aria.stream.ui.components.PressTier

import com.aria.stream.utils.formatWatchDuration

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.data.local.WatchSession
import com.aria.stream.data.local.WatchStatsStore
import com.aria.stream.ui.components.AriaIcons
import java.util.Calendar

/**
 * The full watch log: every stretch of watching, newest first, grouped by the
 * 06:00 day it started in and then by title. It is a long list, so each row is
 * one line of information and nothing is nested deeper than that.
 */
@Composable
fun WatchLogScreen(
    sessions: List<WatchSession>,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val days = remember(sessions) {
        sessions.groupBy { WatchStatsStore.dayKeyFor(it.openedAt) }.toList()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .height(44.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(40.dp)
                    .floatingMaterial(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                    .touchTargetAtLeast(44.dp)
                    .pressable(tier = PressTier.Small, onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AriaIcons.ChevronRight,
                    contentDescription = "رجوع",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "سجل المشاهدة",
                modifier = Modifier.align(Alignment.Center),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        if (sessions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "لسه مفيش مشاهدة مسجّلة.",
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            days.forEach { (dayKey, daySessions) ->
                item(key = "day-$dayKey") {
                    DayHeader(
                        label = dayLabel(dayKey),
                        episodes = daySessions.count { it.completed },
                        watchedMs = daySessions.sumOf { it.watchedMs }
                    )
                }
                daySessions.groupBy { it.parentKey }.forEach { (parentKey, byTitle) ->
                    item(key = "title-$dayKey-$parentKey") {
                        TitleHeader(
                            title = byTitle.first().title,
                            posterPath = byTitle.first().posterPath,
                            sessions = byTitle.size,
                            watchedMs = byTitle.sumOf { it.watchedMs }
                        )
                    }
                    items(byTitle, key = { "s-${dayKey}-${it.openedAt}-${it.mediaId}" }) { session ->
                        WatchSessionRow(session = session, showTitle = false)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DayHeader(label: String, episodes: Int, watchedMs: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
        Text(
            text = buildString {
                if (episodes > 0) {
                    append(if (episodes == 1) "حلقة" else "$episodes حلقة")
                    append(" · ")
                }
                append(formatSessionLength(watchedMs))
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
    }
}

@Composable
private fun TitleHeader(title: String, posterPath: String, sessions: Int, watchedMs: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp, 36.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        )
                    )
                )
        ) {
            if (posterPath.isNotBlank()) {
                SharedAsyncImage(
                    raw = posterPath,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(if (sessions == 1) "جلسة واحدة" else "$sessions جلسة")
                    append(" · ")
                    append(formatSessionLength(watchedMs))
                },
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
internal fun WatchSessionRow(session: WatchSession, showTitle: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (showTitle) {
                    session.title.ifBlank { session.episodeLabel }
                } else {
                    session.episodeLabel.ifBlank { session.title }
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = buildString {
                    if (showTitle && session.episodeLabel.isNotBlank()) {
                        append(session.episodeLabel)
                        append(" · ")
                    }
                    append(formatClock(session.openedAt))
                    append(" – ")
                    append(formatClock(session.endedAt))
                    // Quiet diagnostics: which source played it, at what label, and
                    // how long the first frame took.
                    if (session.source.isNotBlank()) {
                        append(" · ")
                        append(session.source)
                    }
                    if (session.quality.isNotBlank()) {
                        append(" · ")
                        append(session.quality)
                    }
                    if (session.failedReason.isNotBlank()) {
                        append(" · فشل: ")
                        append(session.failedReason)
                    }
                    if (session.ttffMs > 0L) {
                        append(" · أول فريم ")
                        append(String.format("%.1f", session.ttffMs / 1000.0))
                        append("ث")
                    }
                },
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = formatSessionLength(session.watchedMs),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
            )
            if (session.completed) {
                Icon(
                    imageVector = AriaIcons.Checkmark,
                    contentDescription = "خلصت",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

// --------------------------------------------------------------- formatting

/** "اليوم" / "أمس" / "الأربعاء · 10 ديسمبر". */
internal fun dayLabel(dayKey: String): String {
    val todayKey = WatchStatsStore.dayKeyFor(System.currentTimeMillis())
    val yesterdayKey = WatchStatsStore.dayKeyFor(System.currentTimeMillis() - 86_400_000L)
    if (dayKey == todayKey) return "اليوم"
    if (dayKey == yesterdayKey) return "أمس"
    val parts = dayKey.split("-")
    if (parts.size != 3) return dayKey
    val year = parts[0].toIntOrNull() ?: return dayKey
    val month = parts[1].toIntOrNull() ?: return dayKey
    val day = parts[2].toIntOrNull() ?: return dayKey
    val cal = Calendar.getInstance()
    cal.set(year, month - 1, day)
    val weekday = when (cal.get(Calendar.DAY_OF_WEEK)) {
        Calendar.SATURDAY -> "السبت"
        Calendar.SUNDAY -> "الأحد"
        Calendar.MONDAY -> "الاثنين"
        Calendar.TUESDAY -> "الثلاثاء"
        Calendar.WEDNESDAY -> "الأربعاء"
        Calendar.THURSDAY -> "الخميس"
        else -> "الجمعة"
    }
    val monthName = MONTHS.getOrElse(month - 1) { "" }
    return "$weekday · $day $monthName"
}

private val MONTHS = listOf(
    "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
    "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
)

/** 22:12 -> "10:12 م". */
internal fun formatClock(timestampMs: Long): String {
    val cal = Calendar.getInstance()
    cal.timeInMillis = timestampMs
    val hour24 = cal.get(Calendar.HOUR_OF_DAY)
    val hour = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    val minute = cal.get(Calendar.MINUTE)
    val suffix = if (hour24 < 12) "ص" else "م"
    return String.format(java.util.Locale.US, "%d:%02d %s", hour, minute, suffix)
}

/** A single session can be under a minute, so seconds are shown below one. */
internal fun formatSessionLength(ms: Long): String {
    if (ms <= 0L) return "0 د"
    if (ms < 60_000L) return "${(ms / 1000L).coerceAtLeast(1L)} ث"
    return formatWatchDuration(ms)
}
