package com.aistudio.cinemios.fxtyr.ui.components.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.aistudio.cinemios.fxtyr.ui.components.AppMenuButton
import com.aistudio.cinemios.fxtyr.ui.components.AppMenuItem
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons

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

/**
 * One action inside the expanding capsule.
 */
data class AppMenuAction(
    val text: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

/** Detail-header three-dots capsule: full-screen poster/backdrop viewing. */
@Composable
fun PosterActionsMenu(
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    onViewPoster: () -> Unit,
    onViewBackdrop: () -> Unit,
    extraActions: List<AppMenuAction> = emptyList(),
    showImageActions: Boolean = true,
    modifier: Modifier = Modifier
) {
    val imageActions = if (showImageActions) {
        listOf(
            AppMenuAction("عرض البوستر", Icons.Outlined.Image, onViewPoster),
            AppMenuAction("عرض الغلاف", Icons.Outlined.Landscape, onViewBackdrop)
        )
    } else {
        emptyList()
    }
    // The menu keeps its own open state now, so the caller's flags are unused.
    AppMenuButton(
        items = (imageActions + extraActions).map { action ->
            AppMenuItem(label = action.text, icon = action.icon, onClick = action.onClick)
        },
        modifier = modifier
    )
}
