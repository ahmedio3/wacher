package com.aistudio.cinemios.fxtyr.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun shimmerBrush(
    showShimmer: Boolean = true,
    targetValue: Float = 1000f
): Brush {
    val baseColor = MaterialTheme.colorScheme.surface
    val shimmerColor = MaterialTheme.colorScheme.surfaceVariant
    return if (showShimmer) {
        val shimmerColors = listOf(
            baseColor,
            shimmerColor,
            baseColor
        )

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

        Brush.linearGradient(
            colors = shimmerColors,
            start = Offset.Zero,
            end = Offset(x = translateAnimation.value, y = translateAnimation.value)
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color.Transparent, Color.Transparent),
            start = Offset.Zero,
            end = Offset.Zero
        )
    }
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
