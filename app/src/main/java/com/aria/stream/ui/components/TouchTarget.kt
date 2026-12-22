package com.aria.stream.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/**
 * An invisible hit area, centred on the slot that hosts it. The drawn control
 * keeps its own size and position; only the touchable area grows, so a small
 * icon can still be hit without a bigger circle on screen. The drawn control
 * is the [content], centred inside, so the shared press feedback (1.4.22)
 * scales and fades what the finger actually sees instead of an empty box.
 */
@Composable
fun TouchTarget(
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {}
) {
    Box(
        modifier = modifier
            .requiredSize(width = width, height = height)
            .pressClickable(tier = PressTier.Small, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
