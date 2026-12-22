package com.aria.stream.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * The one shimmer animation every skeleton in the app shares.
 *
 * Each skeleton used to run its own infinite transition, so a grid of
 * placeholders meant a grid of animations all waking the frame clock. Now
 * [ShimmerAnimationHost] at the root owns a single transition and hands the
 * same brush to every skeleton through [LocalShimmerState]. The transition
 * only exists while at least one skeleton is on screen: skeletons register
 * themselves in [users], and the host stops animating when the count falls
 * back to zero, so an idle app pays nothing for it.
 */
class ShimmerState {
    var users by mutableIntStateOf(0)
    var brush by mutableStateOf<Brush?>(null)
}

val LocalShimmerState = compositionLocalOf<ShimmerState?> { null }

@Composable
fun ShimmerAnimationHost(content: @Composable () -> Unit) {
    val state = remember { ShimmerState() }
    if (state.users > 0) {
        val baseColor = MaterialTheme.colorScheme.surface
        val shimmerColor = MaterialTheme.colorScheme.surfaceVariant
        val transition = rememberInfiniteTransition(label = "shimmer")
        val translateAnimation = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1000f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmer_anim"
        )
        val brush = Brush.linearGradient(
            colors = listOf(baseColor, shimmerColor, baseColor),
            start = Offset.Zero,
            end = Offset(x = translateAnimation.value, y = translateAnimation.value)
        )
        SideEffect { state.brush = brush }
    }
    CompositionLocalProvider(LocalShimmerState provides state, content = content)
}

@Composable
fun shimmerBrush(
    showShimmer: Boolean = true,
    targetValue: Float = 1000f
): Brush {
    if (!showShimmer) {
        return Brush.linearGradient(
            colors = listOf(Color.Transparent, Color.Transparent),
            start = Offset.Zero,
            end = Offset.Zero
        )
    }
    val state = LocalShimmerState.current
    if (state == null) {
        // No host above (a preview or a test): fall back to a private
        // animation so the skeleton still shimmers on its own.
        val baseColor = MaterialTheme.colorScheme.surface
        val shimmerColor = MaterialTheme.colorScheme.surfaceVariant
        val transition = rememberInfiniteTransition(label = "shimmer")
        val translateAnimation = transition.animateFloat(
            initialValue = 0f,
            targetValue = targetValue,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmer_anim"
        )
        return Brush.linearGradient(
            colors = listOf(baseColor, shimmerColor, baseColor),
            start = Offset.Zero,
            end = Offset(x = translateAnimation.value, y = translateAnimation.value)
        )
    }
    DisposableEffect(state) {
        state.users++
        onDispose { state.users-- }
    }
    // The shared brush, or the same gradient at rest for the first frame
    // before the host's transition has produced a value.
    return state.brush ?: Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.surface
        ),
        start = Offset.Zero,
        end = Offset(x = targetValue, y = targetValue)
    )
}

@Composable
fun SkeletonItem(
    width: Dp,
    height: Dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier,
    showShimmer: Boolean = true
) {
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .background(shimmerBrush(showShimmer), shape = RoundedCornerShape(cornerRadius))
    )
}

/**
 * A skeleton that fills the width it is given, for blocks that must match a
 * full-width element. A fixed width overflows a 360dp screen once padding is
 * added, and then the real content snaps to a different size.
 */
@Composable
fun SkeletonBlock(
    height: Dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier,
    showShimmer: Boolean = true
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(shimmerBrush(showShimmer), shape = RoundedCornerShape(cornerRadius))
    )
}

/**
 * Holds the shimmer back for [delayMillis] so a fast load never flashes a
 * skeleton. The space is reserved by the caller either way, so nothing jumps.
 */
@Composable
fun rememberDelayedSkeleton(loading: Boolean, delayMillis: Long = 180L): Boolean {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) {
            delay(delayMillis)
            visible = true
        } else {
            visible = false
        }
    }
    return loading && visible
}

@Composable
fun SkeletonCardGridLoading(modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(16.dp)) {
        SkeletonItem(width = 140.dp, height = 24.dp)
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) {
                Column {
                    SkeletonItem(width = 110.dp, height = 160.dp, cornerRadius = 16.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    SkeletonItem(width = 90.dp, height = 16.dp)
                }
            }
        }
    }
}
