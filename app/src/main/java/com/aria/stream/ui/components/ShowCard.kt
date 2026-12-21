package com.aria.stream.ui.components

import com.aria.stream.ui.components.TouchTarget
import com.aria.stream.ui.components.AriaIcons
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.WatchlistEntity

data class PressState(
    val interactionSource: MutableInteractionSource,
    val pressed: Boolean
)

@Composable
fun rememberPressState(): PressState {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    return PressState(interactionSource, pressed)
}

@Composable
fun ShowCardContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    isInMyList: Boolean,
    onToggleMyList: (() -> Unit)?,
    onShare: (() -> Unit)?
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
        if (onToggleMyList != null) DropdownMenuItem(
            text = { Text(if (isInMyList) "إزالة من قائمتي" else "إضافة إلى قائمتي") },
            onClick = { onDismiss(); onToggleMyList() },
            leadingIcon = {
                Icon(
                    if (isInMyList) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        if (onShare != null) DropdownMenuItem(
            text = { Text("مشاركة العرض") },
            onClick = { onDismiss(); onShare() },
            leadingIcon = {
                Icon(
                    AriaIcons.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
    }
}

fun shareShow(context: Context, title: String, id: String, mediaType: String) {
    shareShowUrl(context, title, com.aria.stream.utils.ShareLinks.webUrl(mediaType, id))
}

/** Shares an already-built link (used when the override toggle changes the URL). */
fun shareShowUrl(context: Context, title: String, url: String) {
    val intent = android.content.Intent().apply {
        action = android.content.Intent.ACTION_SEND
        putExtra(android.content.Intent.EXTRA_TEXT, "$title\n$url")
        type = "text/plain"
    }
    context.startActivity(android.content.Intent.createChooser(intent, "مشاركة العرض"))
}

@Composable
fun WatchlistPosterCard(
    item: WatchlistEntity,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    isInMyList: Boolean = true,
    onToggleMyList: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val (statusIcon, statusColor) = when (item.status) {
        "WATCHING" -> Pair(AriaIcons.PlayCircle, MaterialTheme.colorScheme.tertiary)
        "COMPLETED" -> Pair(AriaIcons.CheckmarkCircle, Color(0xFF32A852))
        else -> Pair(AriaIcons.BookmarkFilled, MaterialTheme.colorScheme.primary)
    }
    PosterCard(
        title = item.title,
        posterRaw = item.posterPath,
        cornerRadius = 18.dp,
        titleAlign = TextAlign.Center,
        isInMyList = isInMyList,
        modifier = modifier,
        onClick = onClick,
        onToggleMyList = onToggleMyList ?: onRemove,
        onShare = onShare,
        badges = {
            // Status badge (top-end) replaces the rating pill here.
            Box(
                modifier = Modifier
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusColor.copy(alpha = 0.85f))
                    .align(Alignment.TopEnd),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = com.aria.stream.utils.watchStatusLabel(item.status),
                    tint = if (item.status == "WATCHING" || item.status == "COMPLETED") Color.White
                        else MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            if (onRemove != null) {
                Box(
                    modifier = Modifier
                        .padding(6.dp)
                        .size(28.dp)
                        .align(Alignment.TopStart),
                    contentAlignment = Alignment.Center
                ) {
                    TouchTarget(width = 48.dp, height = 48.dp, onClick = { onRemove() })
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "إزالة من قائمتي",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            RatingBadge(item.rating, alignment = Alignment.BottomStart)
        }
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShowShareSheet(
    visible: Boolean,
    title: String,
    id: String,
    mediaType: String,
    onDismiss: () -> Unit,
    onNativeShare: (String) -> Unit
) {
    if (visible) {
        val clipboardManager = LocalClipboardManager.current
        val link = com.aria.stream.utils.ShareLinks.webUrl(mediaType, id)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = link,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp)
                )
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(link))
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("نسخ الرابط", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Button(
                    onClick = { onNativeShare(link) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("مشاركة", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
        }
    }
}
