package com.aria.stream.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The one bottom sheet every screen opens, so they all behave the same way:
 * the sheet opens fully expanded instead of stopping half way
 * (skipPartiallyExpanded), and tapping outside it or swiping it down closes
 * it. Shape, colour and drag handle stay per-sheet parameters with the
 * Material defaults, so adopting this changes behaviour only where the
 * sheets used to disagree, never how a sheet looks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AriaSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    // False while work the sheet started is still running: swipe,
    // scrim and back must not dismiss it from under that work.
    dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val dismissEnabledNow by rememberUpdatedState(dismissEnabled)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            dismissEnabledNow || target != SheetValue.Hidden
        }
    )
    val haptics = rememberAriaHaptics()
    LaunchedEffect(Unit) { haptics(AriaHaptic.SheetOpen) }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        dragHandle = dragHandle,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissEnabled
        ),
        content = content
    )
}
