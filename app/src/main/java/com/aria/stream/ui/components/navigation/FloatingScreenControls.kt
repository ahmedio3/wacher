package com.aria.stream.ui.components.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.AriaHaptic
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.FloatingHairline
import com.aria.stream.ui.components.PressTier
import com.aria.stream.ui.components.floatingMaterial
import com.aria.stream.ui.components.pressable
import com.aria.stream.ui.components.rememberAriaHaptics
import com.aria.stream.ui.components.touchTargetAtLeast

/**
 * Top content padding (below the status bar) for a list that scrolls under
 * [FloatingScreenControls]: the 44dp controls, their 10dp vertical padding
 * and a 12dp breathing gap.
 */
val FloatingControlsHeight = 76.dp

/**
 * The one floating header (1.4.1), in the spirit of the series detail page
 * Ahmed picked as the reference: everything floats, nothing solid sits on
 * top. A round back button, the title inside its own capsule, and whatever
 * actions the page puts at the far edge — content scrolls underneath.
 * Pages give their list [FloatingControlsHeight] of top content padding
 * (plus the status bar inset) instead of a fixed header row.
 */
@Composable
fun FloatingScreenControls(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onBack != null) {
            FloatingBackButton(onClick = onBack)
        }
        if (title != null) {
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .floatingMaterial(
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.surface,
                        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        actions()
    }
}

/** The round floating back button the detail pages use, shared by all. */
@Composable
fun FloatingBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(44.dp)
            .floatingMaterial(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )
            .touchTargetAtLeast(44.dp)
            .pressable(tier = PressTier.Small, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = AriaIcons.ChevronRight,
            contentDescription = "رجوع",
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * The sliding segmented capsule from the portrait player, generalised
 * (1.4.1): one pill glides under the labels on the calm dock spring
 * instead of each segment painting its own background. The player runs
 * left-to-right, the rest of the app right-to-left, so the glide follows
 * the layout direction.
 */
@Composable
fun AriaSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAriaHaptics()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val animatedIndex by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 170f),
        label = "segmented_slide"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .border(
                FloatingHairline,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                CircleShape
            )
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(3.dp)) {
            val slotWidth = maxWidth / options.size
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = ((if (isRtl) -1 else 1) * slotWidth.toPx() * animatedIndex).toInt(),
                            y = 0
                        )
                    }
                    .width(slotWidth)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
            )
            Row(modifier = Modifier.fillMaxSize()) {
                options.forEachIndexed { index, label ->
                    val isSelected = index == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .pressable(tier = PressTier.Medium, onClick = {
                                if (index != selected) haptics(AriaHaptic.TabSwitch)
                                onSelect(index)
                            })
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
