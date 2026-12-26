package com.aria.stream.ui.components.detail

import com.aria.stream.ui.components.shimmerBrush

import com.aria.stream.ui.components.SkeletonItem

import com.aria.stream.ui.components.SkeletonBlock

import com.aria.stream.ui.components.AriaIcons
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.data.remote.TmdbCast
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.rememberPressState
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.pressClickable

/**
 * The small "عروض مشابهة" chip that sits on the story heading row: the same
 * shape and border as a genre chip, plus a chevron pointing forward in RTL.
 */
@Composable
fun SimilarShowsChip(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .pressClickable(onClick = onClick)
            .padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "عروض مشابهة",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
        )
        Spacer(modifier = Modifier.width(2.dp))
        Icon(
            imageVector = AriaIcons.ChevronLeft,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
fun CastCompactCircleCard(cast: TmdbCast) {
    CastCircleCard(
        name = cast.name ?: "ممثل",
        imageUrl = cast.profilePath?.takeIf { it.isNotBlank() }
            ?.let { "https://image.tmdb.org/t/p/w185$it" }
    )
}

/**
 * One cast face with a name under it, for any catalog: TMDB profile
 * paths and extension actor images (full urls) draw the same circle.
 */
@Composable
fun CastCircleCard(name: String, imageUrl: String?, role: String? = null) {
    Column(
        modifier = Modifier.width(66.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (!imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(24.dp)
                        .align(Alignment.Center)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        if (!role.isNullOrBlank()) {
            Text(
                text = role,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun DetailSkeleton() {
    // Mirrors DetailHeader's real bounds — full-width backdrop, centred
    // title, meta row, genre chips, action row — so the page does not jump
    // when the data lands (1.4.1). The old skeleton was a padded 200dp box
    // that matched nothing on the page.
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(290.dp)
                .background(shimmerBrush())
        )
        Spacer(modifier = Modifier.height(16.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SkeletonItem(width = 200.dp, height = 30.dp, cornerRadius = 8.dp)
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonItem(width = 44.dp, height = 16.dp, cornerRadius = 6.dp)
                SkeletonItem(width = 52.dp, height = 16.dp, cornerRadius = 6.dp)
                SkeletonItem(width = 64.dp, height = 16.dp, cornerRadius = 6.dp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) {
                    SkeletonItem(width = 72.dp, height = 28.dp, cornerRadius = 8.dp)
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SkeletonBlock(height = 52.dp, cornerRadius = 14.dp, modifier = Modifier.weight(1.5f))
                SkeletonItem(width = 52.dp, height = 52.dp, cornerRadius = 14.dp)
                SkeletonItem(width = 52.dp, height = 52.dp, cornerRadius = 14.dp)
            }
            Spacer(modifier = Modifier.height(24.dp))
            SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
            Spacer(modifier = Modifier.height(8.dp))
            SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth(0.7f)) {
                SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
            }
        }
    }
}

@Composable
fun ErrorContent(msg: String, onRetry: (() -> Unit)? = null) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = msg,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                textAlign = TextAlign.Center
            )
            if (onRetry != null) {
                Spacer(modifier = Modifier.height(16.dp))
                AriaOutlinedButton(onClick = onRetry, shape = RoundedCornerShape(50)) {
                    Text(text = "إعادة المحاولة")
                }
            }
        }
    }
}

@Composable
fun ShowsHorizontalRow(
    shows: List<TmdbMediaItem>,
    onItemClick: (Int, String) -> Unit,
    isInMyList: (TmdbMediaItem) -> Boolean = { false },
    onToggleMyList: ((TmdbMediaItem) -> Unit)? = null,
    onShare: ((TmdbMediaItem) -> Unit)? = null
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
    ) {
        items(shows.take(20), key = { "${it.id}-${it.mediaType}" }) { show ->
            ShowsHorizontalCard(
                show = show,
                onClick = onItemClick,
                isInMyList = isInMyList(show),
                onToggleMyList = onToggleMyList?.let { toggle -> { toggle(show) } },
                onShare = onShare?.let { share -> { share(show) } }
            )
        }
    }
}

@Composable
fun ShowsHorizontalCard(
    show: TmdbMediaItem,
    onClick: (Int, String) -> Unit,
    isInMyList: Boolean = false,
    onToggleMyList: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null
) {
    PosterCard(
        title = show.title ?: show.name ?: "غير معروف",
        posterRaw = show.posterPath ?: "",
        rating = show.voteAverage ?: 0.0,
        cardWidth = 120.dp,
        cornerRadius = 14.dp,
        titleMaxLines = 2,
        titleAlign = TextAlign.Center,
        isInMyList = isInMyList,
        onClick = { onClick(show.id, show.mediaType ?: "movie") },
        onToggleMyList = onToggleMyList,
        onShare = onShare
    )
}



/**
 * The one primary action button of a detail page ("مشاهدة الآن", "تنزيل
 * المسلسل كاملًا"): TMDB movie, TMDB series and MovieBox all draw this.
 */
@Composable
fun DetailPrimaryActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 15.sp,
    iconSize: androidx.compose.ui.unit.Dp? = null
) {
    AriaButton(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = if (iconSize != null) Modifier.size(iconSize) else Modifier
            )
            Text(text, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = fontSize)
        }
    }
}

/**
 * The story block shared by the TMDB movie, TMDB series and MovieBox detail
 * pages: heading (with the similar-shows chip when the page offers one) and
 * the overview, Latin text left-to-right in the mono face as before.
 */
@Composable
fun DetailOverviewSection(
    title: String,
    overview: String?,
    emptyText: String,
    onOpenSimilar: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Right,
            modifier = Modifier.weight(1f)
        )
        if (onOpenSimilar != null) {
            SimilarShowsChip(onClick = onOpenSimilar)
        }
    }
    Spacer(modifier = Modifier.height(6.dp))
    val text = if (overview.isNullOrEmpty()) emptyText else overview
    val latin = isLatinText(overview ?: "")
    // Long stories collapse to a few lines with «عرض المزيد» /
    // «عرض أقل», the same on MAL and TMDB; the toggle only appears
    // when the text actually overflows the collapsed height.
    var expanded by remember(text) {
        mutableStateOf(false)
    }
    var overflows by remember(text) {
        mutableStateOf(false)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(
            lineHeight = 22.sp,
            fontFamily = if (latin) JetBrainsMonoFontFamily else null,
            textDirection = if (latin) TextDirection.Ltr else TextDirection.Unspecified
        ),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
        textAlign = if (latin) TextAlign.Left else TextAlign.Right,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            if (!expanded) overflows = layout.hasVisualOverflow
        },
        modifier = Modifier.fillMaxWidth()
    )
    if (overflows || expanded) {
        Text(
            text = if (expanded) "عرض أقل" else "عرض المزيد",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold
            ),
            modifier = Modifier
                .padding(top = 4.dp)
                .pressClickable { expanded = !expanded }
                .padding(vertical = 4.dp)
        )
    }
}
