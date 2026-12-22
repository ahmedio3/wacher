package com.aria.stream.ui.navigation

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.aria.stream.ui.components.AriaHaptic
import com.aria.stream.ui.components.rememberAriaHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Interactive edge swipe-back (1.4.2), the last piece of the iOS motion
 * set: dragging from the leading edge (the right in Arabic) pulls the
 * current screen with the finger while the previous screen parallaxes
 * in underneath at 30% drift under a lifting dim. Crossing 35% of the
 * width ticks once; releasing past it (or flicking) pops, releasing
 * short of it springs back.
 *
 * The gesture lives in a narrow 22dp edge strip and only claims the
 * touch once the drag is clearly horizontal, so horizontal rails and
 * edge buttons keep working. The player is excluded by the caller —
 * it owns its own gestures.
 *
 * NavHost does not compose the previous screen, so the reveal shows a
 * downscaled snapshot of it, captured while it was on screen (on
 * settle, then refreshed every few seconds). Without a snapshot —
 * old Android, a player underneath — the reveal is a dimmed surface
 * and the pop still lands with the parallax transition.
 */

/** Shared flag so a swipe-committed pop skips the timed transition:
 *  the finger already animated the screen off. */
class SwipeBackController {
    var suppressPopTransition by mutableStateOf(false)
        internal set
}

@Composable
fun rememberSwipeBackController(): SwipeBackController = remember { SwipeBackController() }

private val EdgeStripWidth = 22.dp
private const val COMMIT_FRACTION = 0.35f
private const val FLICK_VELOCITY_PX = 1200f

@Composable
fun EdgeSwipeBackBox(
    controller: SwipeBackController,
    canSwipeBack: Boolean,
    snapshotKey: String?,
    previousSnapshotKey: String?,
    routeKey: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val haptics = rememberAriaHaptics()
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current

    // Travel toward the exit edge, always >= 0; sign applied at draw.
    val travel = remember { Animatable(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    var snapshots by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }

    // Keep a snapshot of the screen on show, keyed by stack depth, so
    // the screen underneath is ready when a swipe reveals it.
    LaunchedEffect(routeKey, snapshotKey) {
        val window = activity?.window ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@LaunchedEffect
        if (routeKey?.startsWith("player") == true ||
            routeKey?.startsWith("offline_player") == true
        ) {
            return@LaunchedEffect
        }
        suspend fun capture() {
            if (travel.value != 0f) return
            val decor = window.decorView
            if (decor.width == 0 || decor.height == 0) return
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            val result = suspendCancellableCoroutine<Bitmap?> { continuation ->
                PixelCopy.request(
                    window,
                    bitmap,
                    { copyResult ->
                        continuation.resume(
                            if (copyResult == PixelCopy.SUCCESS) bitmap else null
                        )
                    },
                    Handler(Looper.getMainLooper())
                )
            } ?: return
            val scaled = Bitmap.createScaledBitmap(
                result,
                (result.width / 2).coerceAtLeast(1),
                (result.height / 2).coerceAtLeast(1),
                true
            )
            val key = snapshotKey ?: return
            // Keep the last few screens only; each snapshot is a
            // downscaled full-screen bitmap.
            snapshots = (snapshots + (key to scaled.asImageBitmap()))
                .entries.toList().takeLast(4).associate { it.key to it.value }
        }
        delay(550)
        capture()
        while (true) {
            delay(4_000)
            capture()
        }
    }

    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val dockCropPx = with(density) { 120.dp.roundToPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { widthPx = it.width }
            .pointerInput(canSwipeBack, isRtl) {
                if (!canSwipeBack) return@pointerInput
                val edgePx = EdgeStripWidth.toPx()
                awaitPointerEventScope {
                    while (true) {
                        val downEvent = awaitPointerEvent(PointerEventPass.Initial)
                        val down = downEvent.changes.firstOrNull { it.changedToDown() }
                            ?: continue
                        val width = size.width.toFloat()
                        val inEdge = if (isRtl) {
                            down.position.x >= width - edgePx
                        } else {
                            down.position.x <= edgePx
                        }
                        if (!inEdge) continue

                        var dragging = false
                        var totalDx = 0f
                        var totalDy = 0f
                        var lastX = down.position.x
                        var lastY = down.position.y
                        var crossed = false
                        var cancelled = false
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)

                        var finished = false
                        while (!finished) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: break
                            if (dragging && event.changes.count { it.pressed } > 1) {
                                cancelled = true
                                break
                            }
                            val dx = change.position.x - lastX
                            val dy = change.position.y - lastY
                            lastX = change.position.x
                            lastY = change.position.y
                            totalDx += dx
                            totalDy += dy
                            tracker.addPosition(change.uptimeMillis, change.position)

                            if (!dragging) {
                                val backDx = if (isRtl) -totalDx else totalDx
                                val forwardDx = -backDx
                                when {
                                    backDx > viewConfiguration.touchSlop &&
                                        abs(totalDx) > abs(totalDy) * 1.2f ->
                                        dragging = true
                                    abs(totalDy) > viewConfiguration.touchSlop * 1.5f ||
                                        forwardDx > viewConfiguration.touchSlop ->
                                        break // not a back swipe; leave it alone
                                }
                            }
                            if (dragging) {
                                change.consume()
                                val backDist = (if (isRtl) -totalDx else totalDx)
                                    .coerceIn(0f, width)
                                scope.launch { travel.snapTo(backDist) }
                                val past = backDist > width * COMMIT_FRACTION
                                if (past && !crossed) {
                                    crossed = true
                                    haptics(AriaHaptic.Selection)
                                } else if (!past) {
                                    crossed = false
                                }
                            }
                            if (!change.pressed && change.previousPressed) {
                                finished = true
                            }
                        }

                        if (dragging) {
                            val velocity = tracker.calculateVelocity().x
                            val backVelocity = if (isRtl) -velocity else velocity
                            val dist = travel.value
                            val commit = !cancelled &&
                                (dist > width * COMMIT_FRACTION ||
                                    (backVelocity > FLICK_VELOCITY_PX &&
                                        dist > width * 0.08f))
                            if (commit) {
                                scope.launch {
                                    travel.animateTo(
                                        width,
                                        tween(260, easing = IosNavEasing)
                                    )
                                    controller.suppressPopTransition = true
                                    onBack()
                                    travel.snapTo(0f)
                                    delay(80)
                                    controller.suppressPopTransition = false
                                }
                            } else {
                                scope.launch {
                                    travel.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.86f, stiffness = 340f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
    ) {
        val dist = travel.value
        if (dist > 0.5f && widthPx > 0) {
            val snapshot = previousSnapshotKey?.let { snapshots[it] }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // The covered screen rests at 30% drift and
                        // settles to zero as the top screen leaves.
                        val drift = (widthPx - dist) * 0.30f
                        translationX = if (isRtl) drift else -drift
                    }
            ) {
                if (snapshot != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Crop the status bar and the dock out of the
                        // snapshot: both stay live on top, so drawing
                        // them again would ghost.
                        val scaleY = snapshot.height.toFloat() / size.height
                        val srcTop = (statusBarPx * scaleY).toInt()
                            .coerceIn(0, snapshot.height - 1)
                        val srcBottomCrop = (dockCropPx * scaleY).toInt()
                        val srcHeight = (snapshot.height - srcTop - srcBottomCrop)
                            .coerceAtLeast(1)
                        val dstHeight = (size.height - statusBarPx - dockCropPx)
                            .toInt().coerceAtLeast(1)
                        drawImage(
                            image = snapshot,
                            srcOffset = IntOffset(0, srcTop),
                            srcSize = IntSize(snapshot.width, srcHeight),
                            dstOffset = IntOffset(0, statusBarPx),
                            dstSize = IntSize(size.width.toInt(), dstHeight)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color.Black.copy(
                                alpha = 0.28f * (1f - dist / widthPx).coerceIn(0f, 1f)
                            )
                        )
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = if (isRtl) -dist else dist
                    if (dist > 0.5f) {
                        // The leading-edge shadow iOS casts on the
                        // screen underneath while it slides.
                        shadowElevation = 28f
                        shape = RectangleShape
                        clip = false
                    }
                }
        ) {
            content()
        }
    }
}
