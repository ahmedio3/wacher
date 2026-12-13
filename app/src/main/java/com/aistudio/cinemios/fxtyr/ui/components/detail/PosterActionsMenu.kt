package com.aistudio.cinemios.fxtyr.ui.components.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * One circular action inside the floating capsule at the top of detail pages.
 * Lives here so the TMDB and MovieBox detail headers share it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailCapsuleAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** One action row inside [AppActionsMenu]. */
data class AppMenuAction(
    val text: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

/**
 * The shared dropdown menu used across the app. Flat list of actions so new
 * items can be appended wherever it is reused.
 */
@Composable
fun AppActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: List<AppMenuAction>
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        shadowElevation = 8.dp,
        tonalElevation = 0.dp
    ) {
        actions.forEach { action ->
            DropdownMenuItem(
                text = { Text(action.text) },
                onClick = { onDismiss(); action.onClick() },
                leadingIcon = {
                    Icon(
                        action.icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }
    }
}

/** Detail-header three-dots menu: full-screen poster/backdrop viewing. */
@Composable
fun PosterActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onViewPoster: () -> Unit,
    onViewBackdrop: () -> Unit,
    extraActions: List<AppMenuAction> = emptyList(),
    showImageActions: Boolean = true
) {
    val imageActions = if (showImageActions) {
        listOf(
            AppMenuAction("عرض البوستر", Icons.Outlined.Image, onViewPoster),
            AppMenuAction("عرض الغلاف", Icons.Outlined.Landscape, onViewBackdrop)
        )
    } else {
        emptyList()
    }
    AppActionsMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        actions = imageActions + extraActions
    )
}
