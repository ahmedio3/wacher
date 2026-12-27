package com.aria.stream.ui.components.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.PressTier
import com.aria.stream.ui.components.pressFeedback
import com.aria.stream.ui.components.touchTargetAtLeast
import com.aria.stream.ui.theme.IBMPlexSansArabicFontFamily
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.formatPlayerTime

/**
 * Shared player controls, used by both the portrait overlay and the landscape
 * chrome so a control fix lands in one place instead of two.
 *
 * The position and duration arrive as [State] holders and are read only
 * inside these small leaf composables. The playback ticker therefore
 * recomposes the seek bar and the time label, never the whole player screen
 * that hosts them.
 */

/** How often the position ticker wakes, by what actually needs the position. */
fun playerTickerDelayMs(controlsVisible: Boolean, subtitlesVisible: Boolean): Long =
    if (controlsVisible || subtitlesVisible) 500L else 1_000L

/**
 * Aspect ratio (width / height) of the portrait video container for a
 * video of [videoAspect]. The container follows the video's real
 * shape instead of forcing 16:9: a vertical TikTok-style video gets
 * a tall container at nearly full width instead of a small picture
 * boxed in black, and a 4:3 or ultrawide video gets its own shape.
 * The height is capped at 80% of the screen so the content below
 * the video keeps room; inside the cap the player fits the video
 * undistorted. Unknown size keeps the old 16:9.
 */
fun portraitVideoContainerAspect(
    videoAspect: Float?,
    screenWidthDp: Float,
    screenHeightDp: Float,
): Float {
    val fallback = 16f / 9f
    if (videoAspect == null || !videoAspect.isFinite() || videoAspect <= 0f) {
        return fallback
    }
    if (screenWidthDp <= 0f || screenHeightDp <= 0f) return videoAspect
    val minAspect = screenWidthDp / (screenHeightDp * 0.80f)
    return videoAspect.coerceAtLeast(minAspect)
}

/**
 * How much playback must pass between progress saves. The exact position is
 * still saved on pause, on leaving the player and on switching episodes, so
 * resume accuracy does not depend on this cadence.
 */
const val PLAYER_PROGRESS_SAVE_INTERVAL_MS = 10_000L

/**
 * How much already-played media the player keeps behind the playhead.
 * Without a back buffer every ten-second rewind threw the played
 * part away and loaded it again; thirty seconds covers the rewind
 * (and a second one) from memory, YouTube-style, while staying
 * small enough for a low-memory phone. It is memory only: nothing
 * is written to disk, and an expired stream link is never revived
 * from a stale disk cache.
 */
const val PLAYER_BACK_BUFFER_MS = 30_000

@Composable
fun PlayerSeekBar(
    positionState: State<Long>,
    durationState: State<Long>,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    thumbRadius: Dp = 5.dp,
    inactiveAlpha: Float = 0.35f,
    previewOffsetY: Dp = (-34).dp,
    bufferedState: State<Long>? = null,
    onDraggingChanged: (Boolean) -> Unit = {}
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val totalDuration = durationState.value
    val currentPosition = positionState.value
    val progress = if (isDragging) {
        dragFraction
    } else if (totalDuration > 0) {
        (currentPosition.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val trackColor = MaterialTheme.colorScheme.primary
    val inactiveColor = Color.White.copy(alpha = inactiveAlpha)
    val bufferedFraction = if (totalDuration > 0) {
        ((bufferedState?.value ?: 0L).toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    // The thumb and track swell while scrubbing, then settle back.
    val animatedThumbRadius by animateDpAsState(
        targetValue = if (isDragging) thumbRadius * 1.7f else thumbRadius,
        label = "seek_thumb_radius"
    )
    val animatedTrackHeight by animateDpAsState(
        targetValue = if (isDragging) 5.dp else 3.dp,
        label = "seek_track_height"
    )

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val duration = durationState.value
                    if (duration > 0 && size.width > 0) {
                        val percent = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeek((percent * duration).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        onDraggingChanged(true)
                        if (size.width > 0) {
                            dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        }
                    },
                    onDrag = { change, _ ->
                        if (size.width > 0) {
                            dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        }
                        change.consume()
                    },
                    onDragEnd = {
                        isDragging = false
                        onDraggingChanged(false)
                        val duration = durationState.value
                        if (duration > 0) {
                            onSeek((dragFraction * duration).toLong())
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        onDraggingChanged(false)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeight = animatedTrackHeight.toPx()
            val thumbPx = animatedThumbRadius.toPx()
            val centerY = size.height / 2
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(0f, centerY - trackHeight / 2),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2)
            )
            // Buffered-ahead portion, brighter than the empty track.
            val bufferedWidth = size.width * bufferedFraction
            if (bufferedWidth > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.55f),
                    topLeft = Offset(0f, centerY - trackHeight / 2),
                    size = Size(bufferedWidth, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2)
                )
            }
            val activeWidth = size.width * progress
            if (activeWidth > 0f) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, centerY - trackHeight / 2),
                    size = Size(activeWidth, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2)
                )
            }
            val thumbX = activeWidth.coerceIn(thumbPx, (size.width - thumbPx).coerceAtLeast(thumbPx))
            drawCircle(
                color = trackColor,
                radius = thumbPx,
                center = Offset(thumbX, centerY)
            )
        }

        if (isDragging && totalDuration > 0) {
            val previewPos = (dragFraction * totalDuration).toLong()
            // The preview rides above the finger, clamped to the bar.
            val previewX = (maxWidth * dragFraction - 30.dp)
                .coerceIn(0.dp, (maxWidth - 60.dp).coerceAtLeast(0.dp))
            Text(
                text = formatPlayerTime(previewPos),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = previewX, y = previewOffsetY)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = JetBrainsMonoFontFamily,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

/** "00:00 / 00:00" — reads the position itself so its parent never does. */
@Composable
fun PlayerElapsedDurationText(
    positionState: State<Long>,
    durationState: State<Long>,
    modifier: Modifier = Modifier
) {
    Text(
        text = "${formatPlayerTime(positionState.value)} / ${formatPlayerTime(durationState.value)}",
        color = Color.White,
        fontSize = 11.sp,
        fontFamily = JetBrainsMonoFontFamily,
        style = TextStyle(fontFeatureSettings = "tnum"),
        modifier = modifier
    )
}

/** Elapsed time at one end, total duration at the other (landscape chrome). */
@Composable
fun PlayerTimeRow(
    positionState: State<Long>,
    durationState: State<Long>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            formatPlayerTime(positionState.value),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontFeatureSettings = "tnum"
            )
        )
        Text(
            formatPlayerTime(durationState.value),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontFeatureSettings = "tnum"
            )
        )
    }
}

/** What tapping play/pause should do, given the viewer's intent. */
enum class PlayPauseToggleAction { PLAY, PAUSE }

/**
 * The toggle follows playWhenReady (intent), not isPlaying (actual
 * output): while buffering, isPlaying is false, so keying on it made
 * a tap call play() again instead of pausing, and the icon showed
 * "play" for a video the viewer had asked to play.
 */
fun playPauseToggleAction(playWhenReady: Boolean): PlayPauseToggleAction =
    if (playWhenReady) PlayPauseToggleAction.PAUSE else PlayPauseToggleAction.PLAY

/**
 * The one play/pause (or buffering) button: portrait centre, landscape centre
 * and the landscape bottom row all draw this, sized by the caller. The
 * icon always shows the intent; buffering adds a small spinner badge
 * instead of replacing the icon and swallowing the tap, so pausing
 * mid-buffer works. [enabled] is only for a stream still resolving,
 * where there is nothing to pause yet.
 */
@Composable
fun PlayerPlayPauseButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Dp = 36.dp,
    containerColor: Color = Color.Black.copy(alpha = 0.5f),
    loadingContainerColor: Color = containerColor,
    iconTint: Color = Color.White,
    loadingColor: Color = Color.White,
    loadingSize: Dp = 36.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = modifier
            .touchTargetAtLeast(44.dp)
            .pressFeedback(pressed, PressTier.Medium)
            .clip(CircleShape)
            .background(if (isLoading) loadingContainerColor else containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
            tint = iconTint,
            modifier = Modifier.size(iconSize)
        )
        if (isLoading) {
            CircularProgressIndicator(
                color = loadingColor,
                strokeWidth = 2.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(loadingSize * 0.5f)
            )
        }
    }
}

/**
 * The subtitle line over the video. Reads the text state itself, so a new
 * line recomposes this overlay only.
 */
@Composable
fun PlayerSubtitleOverlay(
    textState: State<String>,
    isPortrait: Boolean,
    yOffset: Float,
    textSize: Float,
    fontWeight: Int,
    modifier: Modifier = Modifier
) {
    val text = textState.value
    if (text.isEmpty()) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (isPortrait) 12.dp else 24.dp)
            .offset(y = yOffset.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Text(
            text = text,
            color = Color.White,
            style = TextStyle(
                fontFamily = IBMPlexSansArabicFontFamily,
                fontSize = if (isPortrait) (textSize * 0.82f).sp else textSize.sp,
                fontWeight = FontWeight(fontWeight.coerceIn(100, 900)),
                lineHeight = if (isPortrait) (textSize * 1.25f).sp else (textSize * 1.5).sp,
                textAlign = TextAlign.Center,
                shadow = Shadow(
                    color = Color.Black,
                    offset = Offset(2f, 2f),
                    blurRadius = 6f
                )
            ),
            modifier = Modifier
                .padding(bottom = if (isPortrait) 16.dp else 60.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
