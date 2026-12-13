package com.aistudio.cinemios.fxtyr.ui.components.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aistudio.cinemios.fxtyr.ui.theme.PaletteSuccess

/** The gold frame is part of the profile picture for everyone, not a paid badge. */
private val RingGold = Color(0xFFE7C27D)
private val RingChampagne = Color(0xFFF9EBCB)
private val RingDeepGold = Color(0xFFB9853D)

@Composable
fun ProfileAvatar(
    photoUrl: String?,
    showOnlineDot: Boolean = false,
    modifier: Modifier = Modifier,
    size: Dp = 62.dp,
    onClick: (() -> Unit)? = null
) {
    val scale = size.value / 62f
    val gapSize = 56.dp * scale
    val imageSize = 52.dp * scale
    val iconSize = 28.dp * scale
    val onlineDotSize = 15.dp * scale
    val onlineDotPadding = 3.dp * scale

    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .then(clickModifier)
    ) {
        // Static gradient frame: the same gold ring for every user, with no
        // animation so it costs nothing to draw on a weak phone.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    brush = Brush.sweepGradient(
                        colors = listOf(RingGold, RingChampagne, RingDeepGold, RingGold)
                    ),
                    shape = CircleShape
                )
        )

        Box(
            modifier = Modifier
                .size(gapSize)
                .align(Alignment.Center)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
        )

        Box(
            modifier = Modifier
                .size(imageSize)
                .align(Alignment.Center)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            AvatarContent(photoUrl = photoUrl, iconSize = iconSize)
        }

        if (showOnlineDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(onlineDotSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(onlineDotPadding)
                    .clip(CircleShape)
                    .background(PaletteSuccess)
            )
        }
    }
}

@Composable
private fun AvatarContent(photoUrl: String?, iconSize: Dp) {
    if (!photoUrl.isNullOrBlank()) {
        AsyncImage(
            model = photoUrl,
            contentDescription = "صورة الحساب",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
    } else {
        Icon(
            imageVector = Icons.Default.Person,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(iconSize)
        )
    }
}
