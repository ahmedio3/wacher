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
    positionState: State<Long>,
    durationState: State<Long>,
    viewModel: MovieViewModel,
    onSeekTo: (Long) -> Unit,
    bottomPadding: Dp = 84.dp,
    endPadding: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    var markers by remember(tmdbId, season, episode) { mutableStateOf<IntroDbResponse?>(null) }
    // The duration is read once for the lookup; the position is read here, in
    // this small overlay, so the ticker recomposes nothing beyond it.
    val durationMs = durationState.value
    LaunchedEffect(tmdbId, isTv, season, episode) {
        markers = viewModel.skipSegmentsFor(tmdbId, isTv, season, episode, durationMs)
    }

    val positionMs = positionState.value
    val active = remember(markers, positionMs, durationMs) {
        activeSkip(markers, positionMs, durationMs)
    }

    // The pill slides in from its edge and slides back out (1.4.2)
    // instead of popping into existence; the last segment is kept
    // around while the exit runs.
    var shown by remember { mutableStateOf<ActiveSkip?>(null) }
    LaunchedEffect(active) {
        if (active != null) {
            shown = active
        } else {
            kotlinx.coroutines.delay(320)
            shown = null
        }
    }
    val current = shown ?: return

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
        androidx.compose.animation.AnimatedVisibility(
            visible = active != null,
            enter = androidx.compose.animation.slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.86f,
                    stiffness = 320f
                )
            ) + androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(200)
            ),
            exit = androidx.compose.animation.slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = androidx.compose.animation.core.tween(
                    260,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                )
            ) + androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(220)
            )
        ) {
            Box(
                modifier = modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .pressable(tier = PressTier.Medium, onClick = {
                        haptics(AriaHaptic.SkipIntro)
                        onSeekTo(current.targetMs)
                    })
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = current.label,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = IBMPlexSansArabicFontFamily
                )
            }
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
