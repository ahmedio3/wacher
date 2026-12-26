package com.aria.stream.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.PrefsKeys

/**
 * The wide list choice, one for search and the extensions section:
 * true means one work per row with its details, false the poster
 * grid. Stored once, and every surface watching it follows at once.
 */
@Composable
fun rememberWideListMode(): Pair<Boolean, (Boolean) -> Unit> {
    val context = LocalContext.current
    val prefs = remember { AriaPrefs.get(context) }
    var wide by remember {
        mutableStateOf(prefs.getBoolean(PrefsKeys.WIDE_LIST_MODE, false))
    }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences
            .OnSharedPreferenceChangeListener { _, key ->
                if (key == PrefsKeys.WIDE_LIST_MODE) {
                    wide = prefs.getBoolean(PrefsKeys.WIDE_LIST_MODE, false)
                }
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val setWide: (Boolean) -> Unit = { value ->
        wide = value
        prefs.edit().putBoolean(PrefsKeys.WIDE_LIST_MODE, value).apply()
    }
    return wide to setWide
}

/** Grid/wide switch, the same capsule everywhere it appears. */
@Composable
fun WideListModeToggle(
    wide: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAriaHaptics()
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(false to Icons.Filled.GridView, true to Icons.AutoMirrored.Filled.List)
            .forEach { (value, icon) ->
                val selected = wide == value
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 38.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                androidx.compose.ui.graphics.Color.Transparent
                            }
                        )
                        .pressClickable(tier = PressTier.Medium) {
                            if (!selected) {
                                haptics(AriaHaptic.Selection)
                                onChange(value)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = if (value) {
                            "عرض أفقي، كل عمل في صف"
                        } else {
                            "عرض شبكي"
                        },
                        tint = MaterialTheme.colorScheme.onSurface.copy(
                            alpha = if (selected) 1f else 0.65f
                        ),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
    }
}

/**
 * One work per row, the wide alternative to the poster grid in search
 * and the extensions section. A real landscape image (the source
 * declared one, or the poster itself turns out landscape once loaded)
 * is shown full width at 16:9; a portrait poster stays a portrait
 * thumb beside the details, never cropped into a fake backdrop. The
 * extra room carries whatever details the source actually gave:
 * [meta] lines and a short [description], nothing invented.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WideShowRow(
    title: String,
    posterRaw: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** A landscape image the source itself provides (TMDB backdrop,
     * an extension section that declares horizontal images). */
    landscapeRaw: String = "",
    rating: Double = 0.0,
    meta: List<String> = emptyList(),
    description: String = "",
    isInMyList: Boolean = false,
    onToggleMyList: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    badges: @Composable BoxScope.() -> Unit = {}
) {
    val (interactionSource, pressed) = rememberPressState()
    val haptics = rememberAriaHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val hasMenu = onToggleMyList != null || onShare != null

    // The poster itself may be landscape (many extension thumbnails
    // are); once it loads and says so, the row follows its real shape.
    var posterIsLandscape by remember(posterRaw) { mutableStateOf(false) }
    val landscape = landscapeRaw.ifBlank {
        if (posterIsLandscape) posterRaw else ""
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressFeedback(pressed)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = if (hasMenu) {
                    {
                        haptics(AriaHaptic.LongPress)
                        menuExpanded = true
                    }
                } else {
                    null
                }
            )
            .padding(12.dp)
    ) {
        if (landscape.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                SharedAsyncImage(
                    raw = landscape,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                RatingBadge(rating)
                badges()
                if (hasMenu) {
                    ShowCardContextMenu(
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        isInMyList = isInMyList,
                        onToggleMyList = onToggleMyList,
                        onShare = onShare
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            WideRowDetails(title, meta, description)
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .width(92.dp)
                        .aspectRatio(0.71f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (posterRaw.isNotBlank()) {
                        SharedAsyncImage(
                            raw = posterRaw,
                            contentDescription = title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            onImageSize = { width, height ->
                                if (width > height * 6 / 5) {
                                    posterIsLandscape = true
                                }
                            }
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title.take(4),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                    RatingBadge(rating)
                    badges()
                    if (hasMenu) {
                        ShowCardContextMenu(
                            expanded = menuExpanded,
                            onDismiss = { menuExpanded = false },
                            isInMyList = isInMyList,
                            onToggleMyList = onToggleMyList,
                            onShare = onShare
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    WideRowDetails(title, meta, description)
                }
            }
        }
    }
}

@Composable
private fun WideRowDetails(
    title: String,
    meta: List<String>,
    description: String
) {
    Column {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        meta.filter { it.isNotBlank() }.forEach { line ->
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = line,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (description.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * One search result in whichever shape the shared choice says: the
 * poster grid card, or the wide row carrying the extra details.
 * Call sites supply both shapes' data once.
 */
@Composable
fun SearchResultCard(
    wide: Boolean,
    title: String,
    posterRaw: String,
    onClick: () -> Unit,
    landscapeRaw: String = "",
    rating: Double = 0.0,
    subtitle: String = "",
    meta: List<String> = emptyList(),
    description: String = "",
    isInMyList: Boolean = false,
    onToggleMyList: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    badges: @Composable BoxScope.() -> Unit = {}
) {
    if (wide) {
        WideShowRow(
            title = title,
            posterRaw = posterRaw,
            landscapeRaw = landscapeRaw,
            rating = rating,
            meta = meta,
            description = description,
            isInMyList = isInMyList,
            onToggleMyList = onToggleMyList,
            onShare = onShare,
            badges = badges,
            onClick = onClick
        )
    } else {
        PosterCard(
            title = title,
            posterRaw = posterRaw,
            rating = rating,
            subtitle = subtitle,
            titleAlign = androidx.compose.ui.text.style.TextAlign.Center,
            isInMyList = isInMyList,
            onToggleMyList = onToggleMyList,
            onShare = onShare,
            badges = badges,
            onClick = onClick
        )
    }
}
