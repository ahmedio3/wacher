package com.aria.stream.ui.components.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.remote.IntroDbResponse
import com.aria.stream.data.remote.IntroDbSegment
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.theme.IBMPlexSansArabicFontFamily

/** A segment that covers the playhead right now, with the words for its button. */
private data class ActiveSkip(val label: String, val targetMs: Long)

/**
 * The "skip intro / skip recap / skip credits" pill.
 *
 * It draws nothing at all unless a segment from TheIntroDB covers the current
 * position, so a slow lookup, a missing episode or a dead network leave the
 * player exactly as it was. The lookup never blocks playback: it runs beside it
 * with its own budget inside [SkipSegments].
 */
@Composable
fun SkipSegmentOverlay(
    tmdbId: Int,
    isTv: Boolean,
    season: Int,
    episode: Int,
    positionMs: Long,
    durationMs: Long,
    viewModel: MovieViewModel,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var markers by remember(tmdbId, season, episode) { mutableStateOf<IntroDbResponse?>(null) }
    LaunchedEffect(tmdbId, isTv, season, episode) {
        markers = viewModel.skipSegmentsFor(tmdbId, isTv, season, episode, durationMs)
    }

    val active = remember(markers, positionMs, durationMs) {
        activeSkip(markers, positionMs, durationMs)
    } ?: return

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onSeekTo(active.targetMs) }
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text = active.label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = IBMPlexSansArabicFontFamily
        )
    }
}

/** How close to the end of a segment the button stops offering itself. */
private const val TAIL_GUARD_MS = 1_500L

private fun activeSkip(
    markers: IntroDbResponse?,
    positionMs: Long,
    durationMs: Long
): ActiveSkip? {
    if (markers == null || positionMs <= 0L) return null
    fun inside(segments: List<IntroDbSegment>?): Long? = segments?.firstNotNullOfOrNull { segment ->
        val start = segment.startMs ?: 0L
        val end = segment.endMs ?: durationMs
        if (end <= start) return@firstNotNullOfOrNull null
        if (positionMs in start until (end - TAIL_GUARD_MS)) end else null
    }
    inside(markers.recap)?.let { return ActiveSkip("تخطي الملخص", it) }
    inside(markers.intro)?.let { return ActiveSkip("تخطي المقدمة", it) }
    val credits = markers.credits?.firstOrNull { segment ->
        val start = segment.startMs ?: return@firstOrNull false
        positionMs >= start && positionMs < (segment.endMs ?: durationMs) - TAIL_GUARD_MS
    }
    if (credits != null) {
        val target = credits.endMs ?: durationMs
        if (target > positionMs) return ActiveSkip("تخطي النهاية", target)
    }
    return null
}
