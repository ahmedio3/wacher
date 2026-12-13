package com.aistudio.cinemios.fxtyr.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import import androidx.compose.foundation.layout.Spacer
import import com.aistudio.cinemios.fxtyr.ui.components.IosIcons

/** One row of [AppMenuButton]. [destructive] paints the label and icon in the error colour. */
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
 * Tapping the three dots grows the same capsule into the menu, in place: the
 * page's own buttons fade out, the rows fade in, and closing shrinks it back.
 * Nothing is drawn in a separate window, so it cannot land somewhere else on
 * the screen.
 */
@Composable
fun AppMenuCapsule(
    items: List<AppMenuItem>,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (expanded) 24.dp else 50)

    Column(
        modifier = modifier
            .then(if (expanded) Modifier.fillMaxWidth() else Modifier)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .shadow(elevation = 6.dp, shape = shape)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
    ) {
        if (!expanded) {
            Row(
                modifier = Modifier.height(44.dp),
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
                AppMenuTrigger(
                    expanded = false,
                    onClick = { expanded = true }
                )
            }
        } else {
            // The trigger stays in the same corner so the same tap closes it.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                AppMenuTrigger(expanded = true, onClick = { expanded = false })
            }
            items.forEachIndexed { index, item ->
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(180, delayMillis = index * 20)) +
                        slideInVertically(tween(180, delayMillis = index * 20)) { height -> -height / 2 }
                ) {
                    AppMenuRow(item = item, onDismiss = { expanded = false })
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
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
            imageVector = if (expanded) IosIcons.ChevronRight else Icons.Default.MoreVert,
            contentDescription = if (expanded) "إغلاق القائمة" else "المزيد",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun AppMenuRow(item: AppMenuItem, onDismiss: () -> Unit) {
    val contentColor = if (item.destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable {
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
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = item.label,
            fontSize = 15.sp,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
