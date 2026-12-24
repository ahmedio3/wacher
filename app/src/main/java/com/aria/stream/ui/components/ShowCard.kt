package com.aria.stream.ui.components

import kotlinx.coroutines.launch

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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
    AriaMenu(expanded = expanded, onDismiss = onDismiss) {
        if (onToggleMyList != null) AriaMenuRow(
            label = if (isInMyList) "إزالة من قائمتي" else "إضافة إلى قائمتي",
            icon = if (isInMyList) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
            onClick = { onDismiss(); onToggleMyList() }
        )
        if (onShare != null) AriaMenuRow(
            label = "مشاركة العرض",
            icon = AriaIcons.Share,
            onClick = { onDismiss(); onShare() }
        )
    }
}

/**
 * Shares an extension work from a list that only holds its parent id:
 * the saved work description names the provider and detail url, and
 * the link is the same aria://ext the detail page shares.
 */
fun shareExtensionWork(context: Context, title: String, parentId: String) {
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
        val ref = com.aria.stream.data.local.WorkRefStore.get(context, parentId)
        val provider = ref?.providerName?.ifBlank { ref.lastProvider }.orEmpty()
        val url = ref?.detailUrl.orEmpty()
        if (provider.isNotBlank() && url.isNotBlank()) {
            shareShowUrl(
                context,
                title,
                com.aria.stream.utils.ShareLinks
                    .extensionUrl(provider, url, title) + "\n" + url
            )
        } else {
            android.widget.Toast.makeText(
                context,
                "تعذّرت مشاركة هذا العمل، افتحه من البحث مرة واحدة",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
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
    /** Tapping the status badge changes the status (1.4.3, list screen). */
    onStatusClick: (() -> Unit)? = null,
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
            // Status badge (top-end) replaces the rating pill here. Where
            // the screen allows it, tapping the badge changes the status.
            Box(
                modifier = Modifier
                    .padding(6.dp)
                    .size(28.dp)
                    .align(Alignment.TopEnd),
                contentAlignment = Alignment.Center
            ) {
                val badge: @androidx.compose.runtime.Composable () -> Unit = {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(statusColor.copy(alpha = 0.85f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = if (onStatusClick != null) {
                                "تغيير الحالة: ${com.aria.stream.utils.watchStatusLabel(item.status)}"
                            } else {
                                com.aria.stream.utils.watchStatusLabel(item.status)
                            },
                            tint = if (item.status == "WATCHING" || item.status == "COMPLETED") Color.White
                                else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (onStatusClick != null) {
                    TouchTarget(width = 48.dp, height = 48.dp, onClick = onStatusClick) {
                        badge()
                    }
                } else {
                    badge()
                }
            }
            if (onRemove != null) {
                Box(
                    modifier = Modifier
                        .padding(6.dp)
                        .size(28.dp)
                        .align(Alignment.TopStart),
                    contentAlignment = Alignment.Center
                ) {
                    TouchTarget(width = 48.dp, height = 48.dp, onClick = { onRemove() }) {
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
        // Watchlist rows carry their parent id (mb_<subject>, ext_mal<id>);
        // the share link wants the bare subject id, or the MAL form.
        val link = when {
            id.startsWith("ext_mal") ->
                com.aria.stream.utils.ShareLinks.malWebUrl(
                    id.removePrefix("ext_mal").toIntOrNull() ?: 0
                )
            else -> com.aria.stream.utils.ShareLinks.webUrl(
                mediaType, id.removePrefix("mb_")
            )
        }
        AriaSheet(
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
                AriaButton(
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
                AriaButton(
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
