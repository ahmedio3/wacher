package com.aria.stream.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import coil.compose.AsyncImage
import com.aria.stream.data.local.DayWatch
import com.aria.stream.data.local.TitleWatchStat
import com.aria.stream.data.local.WatchStats
import com.aria.stream.data.local.WatchStatsStore
import com.aria.stream.ui.components.IosIcons
import com.aria.stream.ui.theme.PaletteTertiary
import java.util.Calendar

/**
 * The achievements page: how much he watched, how many episodes, and per title.
 * Every number comes from [WatchStats], which the player fills in as it plays, so
 * the page needs no network call and opens instantly.
 */
@Composable
fun StatsScreen(
    stats: WatchStats,
    onBackClick: () -> Unit,
    onOpenTitle: (mediaKey: String, mediaType: String) -> Unit = { _, _ -> },
    onOpenLog: () -> Unit = {},
    modifier: Modifier = Modifier
) {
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
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = IosIcons.ChevronRight,
                    contentDescription = "رجوع",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "إحصائياتي",
                modifier = Modifier.align(Alignment.Center),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        if (!stats.hasAnything) {
            EmptyStats()
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item("total") { TotalCard(stats) }
            item("today") { TodayCard(stats) }
            item("week") { WeekCard(stats.last7Days) }
            if (stats.streakDays >= 2) {
                item("streak") { StreakCard(stats.streakDays) }
            }
            if (stats.titles.isNotEmpty()) {
                item("titles-header") {
                    Text(
                        text = "أكثر الأعمال مشاهدة",
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
                items(stats.titles, key = { it.mediaKey }) { title ->
                    TitleStatRow(
                        title = title,
                        onClick = {
                            // Only TMDB ids can be opened; a MovieBox id has no page yet.
                            if (title.mediaKey.toIntOrNull() != null) {
                                onOpenTitle(title.mediaKey, title.mediaType)
                            }
                        }
                    )
                }
            }
            if (stats.sessions.isNotEmpty()) {
                item("log-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, top = 6.dp)
                            .clickable(onClick = onOpenLog),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "سجل المشاهدة",
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                        Text(
                            text = "كل السجل",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                val recent = stats.sessions.take(15)
                recent.groupBy { WatchStatsStore.dayKeyFor(it.openedAt) }.forEach { (dayKey, daySessions) ->
                    item(key = "preview-day-$dayKey") {
                        DayHeader(
                            label = dayLabel(dayKey),
                            episodes = daySessions.count { it.completed },
                            watchedMs = daySessions.sumOf { it.watchedMs }
                        )
                    }
                    items(daySessions, key = { "preview-${it.openedAt}-${it.mediaId}" }) { session ->
                        WatchSessionRow(session = session)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------- cards

@Composable
private fun TotalCard(stats: WatchStats) {
    val totalMinutes = (stats.totalWatchedMs / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    Card {
        Text(
            text = "وقت المشاهدة الكلي",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            if (hours > 0) {
                Text(
                    text = hours.toString(),
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = " ساعة",
                    modifier = Modifier.padding(bottom = 7.dp),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                Spacer(Modifier.width(14.dp))
            }
            Text(
                text = minutes.toString(),
                fontSize = if (hours > 0) 26.sp else 38.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = " دقيقة",
                modifier = Modifier.padding(bottom = 7.dp),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            MiniStat(
                value = stats.totalEpisodes.toString(),
                label = "حلقة",
                modifier = Modifier.weight(1f)
            )
            MiniStat(
                value = stats.totalTitles.toString(),
                label = "عمل",
                modifier = Modifier.weight(1f)
            )
            MiniStat(
                value = stats.streakDays.toString(),
                label = "يوم متواصل",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TodayCard(stats: WatchStats) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "اليوم",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "من ٦ الصبح لـ ٦ الصبح",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = com.aria.stream.utils.ArabicPlural.episodes(stats.todayEpisodes),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatWatchTime(stats.todayWatchedMs),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun WeekCard(days: List<DayWatch>) {
    Card {
        Text(
            text = "آخر ٧ أيام",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
        Spacer(Modifier.height(12.dp))
        val maxMs = (days.maxOfOrNull { it.watchedMs } ?: 0L).coerceAtLeast(1L)
        val todayKey = com.aria.stream.data.local.WatchStatsStore.dayKeyFor(System.currentTimeMillis())
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            days.forEach { day ->
                val fraction = (day.watchedMs.toFloat() / maxMs).coerceIn(0f, 1f)
                val isToday = day.dayKey == todayKey
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.height(84.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height((if (day.watchedMs > 0L) 12f + 64f * fraction else 6f).dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    when {
                                        isToday && day.watchedMs > 0L -> MaterialTheme.colorScheme.primary
                                        day.watchedMs > 0L -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = weekdayShort(day.dayKey),
                        fontSize = 10.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (isToday) 0.85f else 0.45f)
                    )
                }
            }
        }
    }
}

@Composable
private fun StreakCard(streakDays: Int) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = PaletteTertiary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = com.aria.stream.utils.ArabicPlural.streakDays(streakDays),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "شاهدت فيها كلها حاجة واحدة على الأقل",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
        }
    }
}

@Composable
private fun TitleStatRow(title: TitleWatchStat, onClick: () -> Unit) {
    val openable = title.mediaKey.toIntOrNull() != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .then(if (openable) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp, 62.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        )
                    )
                )
        ) {
            if (title.posterPath.isNotBlank()) {
                AsyncImage(
                    model = if (title.posterPath.startsWith("http")) title.posterPath
                    else "https://image.tmdb.org/t/p/w185${title.posterPath}",
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = buildString {
                    append(if (title.mediaType == "tv") "مسلسل" else "فيلم")
                    if (title.episodes > 0) {
                        append(" · ")
                        append(com.aria.stream.utils.ArabicPlural.episodes(title.episodes))
                    }
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Text(
            text = formatWatchTime(title.watchedMs),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
        )
    }
}

@Composable
private fun MiniStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EmptyStats() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = IosIcons.Sparkles,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "لسه مفيش إحصائيات. أول ما تشاهد حاجة، وقتك وحلقاتك هتتجمع هنا.",
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        content = content
    )
}

// --------------------------------------------------------------- formatting

/** 3_960_000 -> "1 س 6 د" ; 300_000 -> "5 د". */
fun formatWatchTime(ms: Long): String {
    val totalMinutes = (ms / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours س $minutes د"
        hours > 0 -> "$hours س"
        else -> "$minutes د"
    }
}

/** "2026-12-16" -> "الأربعاء" short form, for the week chart. */
private fun weekdayShort(dayKey: String): String {
    val parts = dayKey.split("-")
    if (parts.size != 3) return ""
    val cal = Calendar.getInstance()
    cal.set(parts[0].toIntOrNull() ?: return "", (parts[1].toIntOrNull() ?: return "") - 1, parts[2].toIntOrNull() ?: return "")
    return when (cal.get(Calendar.DAY_OF_WEEK)) {
        Calendar.SATURDAY -> "سبت"
        Calendar.SUNDAY -> "أحد"
        Calendar.MONDAY -> "اثنين"
        Calendar.TUESDAY -> "ثلاثاء"
        Calendar.WEDNESDAY -> "أربعاء"
        Calendar.THURSDAY -> "خميس"
        else -> "جمعة"
    }
}
