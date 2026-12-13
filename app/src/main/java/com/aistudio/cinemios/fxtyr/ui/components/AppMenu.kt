package com.aistudio.cinemios.fxtyr.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons

/** One row of the menu. [destructive] paints the label and icon in the error colour. */
data class AppMenuItem(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val destructive: Boolean = false
)

private val MenuShape = RoundedCornerShape(24.dp)
private val RowHeight = 52.dp
private val MenuGap = 8.dp
private val MenuMargin = 12.dp
private val MenuMaxWidth = 320.dp

/**
 * The floating capsule at the top of a detail page: whatever [content] the page
 * puts in it, then a thin divider, then the three-dots button.
 *
 * Tapping the three dots turns the same capsule into the menu, in place: the
 * page's buttons fade out, the rows fade in, and closing shrinks it back. One
 * animated progress drives the size, the alpha and the corners together, and
 * the scale is applied in the draw layer so nothing is re-measured per frame.
 */
@Composable
fun AppMenuCapsule(
    items: List<AppMenuItem>,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = if (expanded) {
            spring(dampingRatio = 0.7f, stiffness = 500f)
        } else {
            tween(120)
        },
        label = "app_menu_progress"
    )
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val maxMenuWidth = (screenWidth - 32.dp).coerceAtLeast(196.dp)
    // The beige surface sits far enough from the page colour on its own, so the
    // light theme gets no ring and no drop shadow. Dark keeps a whisper of one.
    val onDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val capsuleElevation = if (onDarkSurface) 2.dp else 0.dp
    val menuElevation = if (onDarkSurface) 2.dp else 0.dp
    val cornerDp: Dp = 50.dp * (1f - progress) + 20.dp * progress
    val corner = RoundedCornerShape(cornerDp)
    val pill = RoundedCornerShape(50.dp)

    Box(modifier = modifier) {
        if (!expanded) {
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .then(
                        if (capsuleElevation > 0.dp) {
                            Modifier.shadow(elevation = capsuleElevation, shape = pill)
                        } else {
                            Modifier
                        }
                    )
                    .clip(pill)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                content()
                if (items.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .width(1.dp)
                            .height(20.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    )
                }
                AppMenuTrigger(expanded = false, onClick = { expanded = true })
            }
        } else {
            // Width follows the longest row (text, icon and its padding) plus
            // 16dp of breathing room, between 180dp and the screen minus 32dp.
            Box(
                modifier = Modifier
                    .widthIn(min = 180.dp, max = maxMenuWidth)
                    .width(IntrinsicSize.Max)
                    .graphicsLayer {
                        scaleX = 0.85f + 0.15f * progress
                        scaleY = 0.85f + 0.15f * progress
                        alpha = progress
                        transformOrigin = TransformOrigin(pivotFractionX = 1f, pivotFractionY = 0f)
                    }
                    .then(
                        if (menuElevation > 0.dp) {
                            Modifier.shadow(elevation = menuElevation, shape = corner)
                        } else {
                            Modifier
                        }
                    )
                    .clip(corner)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        AppMenuTrigger(expanded = true, onClick = { expanded = false })
                    }
                    Column {
                        items.forEach { item ->
                            AppMenuRow(item = item, onDismiss = { expanded = false })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppMenuTrigger(expanded: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MoreVert,
            contentDescription = if (expanded) "إغلاق القائمة" else "المزيد",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun AppMenuRow(item: AppMenuItem, onDismiss: () -> Unit) {
    val labelColor = if (item.destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onDismiss()
                item.onClick()
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.label,
            tint = if (item.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = item.label,
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
            color = labelColor,
            textAlign = TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
