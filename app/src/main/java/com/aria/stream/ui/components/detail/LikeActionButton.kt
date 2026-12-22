package com.aria.stream.ui.components.detail

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.utils.formatCount

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.theme.PaletteMutedRed

/**
 * The like control that sits beside the main action button on a TMDB title.
 *
 * Tap likes or unlikes, a long press lists the accounts that liked the title.
 * The width follows the content (a heart and a short number), with a 44dp
 * minimum for the touch target, and animates when the count changes length so
 * nothing snaps.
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
    // A pulse, not a new size: the heart pops and settles back to rest,
    // bigger on liking than on unliking. The first composition (opening
    // an already-liked title) does not pulse.
    val scale = remember { androidx.compose.animation.core.Animatable(1f) }
    var firstComposition by remember { mutableStateOf(true) }
    LaunchedEffect(liked) {
        if (firstComposition) {
            firstComposition = false
            return@LaunchedEffect
        }
        scale.animateTo(
            if (liked) 1.38f else 0.82f,
            tween(130, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        )
        scale.animateTo(
            1f,
            androidx.compose.animation.core.spring(
                dampingRatio = 0.55f,
                stiffness = 420f
            )
        )
    }
    val tint = if (liked) PaletteMutedRed else MaterialTheme.colorScheme.onBackground
    val haptics = rememberAriaHaptics()

    Row(
        modifier = modifier
            .height(52.dp)
            .widthIn(min = 44.dp)
            .animateContentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = onToggle,
                onLongClick = {
                    haptics(AriaHaptic.LongPress)
                    onLongPress()
                }
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (liked) "إلغاء اللايك" else "لايك",
            tint = tint,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
        )
        Spacer(modifier = Modifier.width(5.dp))
        if (countLoading) {
            SkeletonItem(width = 10.dp, height = 10.dp, cornerRadius = 5.dp)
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

