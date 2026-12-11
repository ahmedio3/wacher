package com.aistudio.cinemios.fxtyr.ui.components.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.cinemios.fxtyr.ui.components.SkeletonItem
import com.aistudio.cinemios.fxtyr.ui.theme.PaletteMutedRed

/**
 * The like control that sits beside the main action button on a TMDB title.
 *
 * Tap likes or unlikes, a long press lists the accounts that liked the title.
 * The number keeps a fixed slot so the row never shifts when the count arrives.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailLikeButton(
    liked: Boolean,
    count: Int,
    countLoading: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = if (liked) 1.16f else 1f,
        animationSpec = tween(180),
        label = "likeScale"
    )
    val tint = if (liked) PaletteMutedRed else MaterialTheme.colorScheme.onBackground

    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onToggle, onLongClick = onLongPress)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (liked) "إلغاء اللايك" else "لايك",
            tint = tint,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier.width(26.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (countLoading) {
                SkeletonItem(width = 22.dp, height = 10.dp, cornerRadius = 5.dp)
            } else {
                Text(
                    text = formatCount(count),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = tint
                )
            }
        }
    }
}

/** 1248 -> "1.2k" so the fixed slot stays narrow. */
fun formatCount(count: Int): String = if (count >= 1000) {
    val text = String.format(java.util.Locale.US, "%.1f", count / 1000.0)
    text.removeSuffix(".0") + "k"
} else {
    count.toString()
}
