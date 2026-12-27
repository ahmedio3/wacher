package com.aria.stream.ui.components.player

import com.aria.stream.ui.components.touchTargetAtLeast

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aria.stream.ui.components.AriaIconButton

@Composable
fun PortraitPlayerVideoOverlay(
    showControls: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    playPauseEnabled: Boolean = true,
    positionState: State<Long>,
    durationState: State<Long>,
    bufferedState: State<Long>? = null,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onBack: () -> Unit,
    onExpandToLandscape: () -> Unit,
    /** File or stream URL to read scrub frames from. */
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = showControls || isLoading,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (showControls) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.25f))
        ) {
            // TOP BAR: Back button (visible only when showControls is true)
            if (showControls) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .align(Alignment.TopStart),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AriaIconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(36.dp)
                            .touchTargetAtLeast(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "رجوع",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // CENTER: Big Play / Pause button OR Loading spinner
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading || showControls) {
                    PlayerPlayPauseButton(
                        isPlaying = isPlaying,
                        isLoading = isLoading,
                        onClick = onPlayPause,
                        enabled = playPauseEnabled,
                        modifier = Modifier.size(56.dp),
                        iconSize = 36.dp,
                        containerColor = Color.Black.copy(alpha = 0.5f),
                        loadingContainerColor = Color.Transparent,
                        loadingColor = MaterialTheme.colorScheme.primary,
                        loadingSize = 44.dp
                    )
                }
            }

            // BOTTOM BAR: Seekbar + Time + Expand to Landscape button (visible only when showControls is true)
            if (showControls) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .align(Alignment.BottomCenter)
                ) {
                // Shared seek bar (the same one landscape uses); it reads the
                // position state itself.
                PlayerSeekBar(
                    positionState = positionState,
                    durationState = durationState,
                    bufferedState = bufferedState,
                    onSeek = onSeek,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                )

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Time Text (00:00 / 00:00)
                    PlayerElapsedDurationText(
                        positionState = positionState,
                        durationState = durationState
                    )

                    // Expand to Landscape Fullscreen Button
                    AriaIconButton(
                        onClick = onExpandToLandscape,
                        modifier = Modifier
                            .size(28.dp)
                            .touchTargetAtLeast(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = "ملء الشاشة (وضع أفقي)",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}
}



