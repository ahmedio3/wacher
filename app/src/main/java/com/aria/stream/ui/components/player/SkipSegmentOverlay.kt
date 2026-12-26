package com.aria.stream.ui.components.player

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.pressable

import com.aria.stream.ui.components.PressTier

import com.aria.stream.ui.components.AriaHaptic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.aria.stream.data.remote.IntroDbResponse
import com.aria.stream.data.remote.IntroDbSegment
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.theme.IBMPlexSansArabicFontFamily

/** A segment that covers the playhead right now, with the words for its button. */
private data class ActiveSkip(
    val label: String,
    val startMs: Long,
    val targetMs: Long,
    val autoSkippable: Boolean
)

/**
 * The "skip intro / skip recap / skip credits" pill.
 *
 * It draws nothing at all unless a segment (AniSkip for a MAL work,
 * TheIntroDB otherwise) covers the current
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
    /** MAL id for AniSkip, when the work has one; 0 asks TheIntroDB only. */
    malId: Int = 0,
    positionState: State<Long>,
    durationState: State<Long>,
    viewModel: MovieViewModel,
    onSeekTo: (Long) -> Unit,
    /** Skip intro/recap without a tap (the 1.4.3 setting); credits stay manual. */
    autoSkipIntro: Boolean = false,
    bottomPadding: Dp = 84.dp,
    endPadding: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    var markers by remember(tmdbId, malId, isTv, season, episode) {
        mutableStateOf<IntroDbResponse?>(null)
    }
    // The duration is read once for the lookup; the position is read here, in
    // this small overlay, so the ticker recomposes nothing beyond it.
    val durationMs = durationState.value
    // AniSkip refuses a request without the episode length, so a MAL work
    // waits until the player knows its duration before asking; the key
    // flipping to true is what starts that one lookup. A TMDB-only work
    // asks at once, as before.
    val durationKnown = durationMs > 1_000L
    LaunchedEffect(
        tmdbId, malId, isTv, season, episode,
        if (malId > 0 && isTv) durationKnown else true
    ) {
        if (malId > 0 && isTv && !durationKnown) return@LaunchedEffect
        markers = viewModel.skipSegmentsFor(
            tmdbId, isTv, season, episode, durationMs, malId
        )
    }

    var autoSkippedSegments by remember(tmdbId, malId, isTv, season, episode) {
        mutableStateOf<Set<String>>(emptySet())
    }
    val positionMs = positionState.value
    val active = remember(markers, positionMs, durationMs) {
        activeSkip(markers, positionMs, durationMs)
    } ?: return

    // Auto-skip (1.4.3): intro and recap jump on their own, once per
    // segment in this episode. Seeking back into a segment that was
    // already auto-skipped offers the pill instead of jumping again.
    // Credits keep their button, so the end of an episode is never
    // skipped by surprise.
    val segmentKey = "${active.label}:${active.startMs}:${active.targetMs}"
    if (autoSkipIntro && active.autoSkippable &&
        segmentKey !in autoSkippedSegments
    ) {
        LaunchedEffect(segmentKey) {
            autoSkippedSegments = autoSkippedSegments + segmentKey
            onSeekTo(active.targetMs)
        }
        return
    }

    // A popup, not a box drawn in the player's layout: the player puts a
    // full-screen gesture layer over the video, and anything drawn inside that
    // layout loses every touch to it. A popup has its own window, so a tap lands
    // on the pill and nowhere else; taps outside it still reach the player.
    val density = LocalDensity.current
    val haptics = rememberAriaHaptics()
    Popup(
        alignment = Alignment.BottomEnd,
        offset = IntOffset(
            x = -with(density) { endPadding.roundToPx() },
            y = -with(density) { bottomPadding.roundToPx() }
        ),
        properties = PopupProperties(focusable = false, dismissOnClickOutside = false, dismissOnBackPress = false)
    ) {
        Box(
            modifier = modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.62f))
                .pressable(tier = PressTier.Medium, onClick = {
                    haptics(AriaHaptic.SkipIntro)
                    onSeekTo(active.targetMs)
                })
                .padding(horizontal = 18.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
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
}

/** How close to the end of a segment the button stops offering itself. */
private const val TAIL_GUARD_MS = 1_500L

private fun activeSkip(
    markers: IntroDbResponse?,
    positionMs: Long,
    durationMs: Long
): ActiveSkip? {
    if (markers == null || positionMs <= 0L) return null
    fun inside(
        segments: List<IntroDbSegment>?
    ): Pair<Long, Long>? = segments?.firstNotNullOfOrNull { segment ->
        val start = segment.startMs ?: 0L
        val end = segment.endMs ?: durationMs
        if (end <= start) return@firstNotNullOfOrNull null
        if (positionMs in start until (end - TAIL_GUARD_MS)) start to end else null
    }
    inside(markers.recap)?.let {
        return ActiveSkip("تخطي الملخص", it.first, it.second, autoSkippable = true)
    }
    inside(markers.intro)?.let {
        return ActiveSkip("تخطي المقدمة", it.first, it.second, autoSkippable = true)
    }
    val credits = markers.credits?.firstOrNull { segment ->
        val start = segment.startMs ?: return@firstOrNull false
        positionMs >= start && positionMs < (segment.endMs ?: durationMs) - TAIL_GUARD_MS
    }
    if (credits != null) {
        val target = credits.endMs ?: durationMs
        if (target > positionMs) {
            return ActiveSkip(
                "تخطي النهاية", credits.startMs ?: 0L, target, autoSkippable = false
            )
        }
    }
    return null
}
