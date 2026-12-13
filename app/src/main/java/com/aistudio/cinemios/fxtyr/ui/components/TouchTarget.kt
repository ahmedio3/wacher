package com.aistudio.cinemios.fxtyr.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/**
 * An invisible hit area, centred on the slot that hosts it. The drawn control
 * keeps its own size and position; only the touchable area grows, so a small
 * icon can still be hit without a bigger circle on screen.
 */
@Composable
fun TouchTarget(
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .requiredSize(width = width, height = height)
            .clickable(onClick = onClick)
    )
}
