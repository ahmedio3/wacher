package com.aria.stream.ui.components.detail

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.data.remote.TmdbCast
import com.aria.stream.data.remote.TmdbGenre
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.rememberPressState
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText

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
            .clickable(onClick = onClick)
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
fun FlowGenresRow(genres: List<TmdbGenre>) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        genres.forEach { genre ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = genre.name ?: "",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFamily = if (isLatinText(genre.name ?: "")) JetBrainsMonoFontFamily else null,
                        textDirection = if (isLatinText(genre.name ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                    )
                )
            }
        }
    }
}

@Composable
fun CastCompactCircleCard(cast: TmdbCast) {
    val faceUrl = "https://image.tmdb.org/t/p/w185${cast.profilePath}"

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
            if (!cast.profilePath.isNullOrEmpty()) {
                AsyncImage(
                    model = faceUrl,
                    contentDescription = cast.name,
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
            text = cast.name ?: "ممثل",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun DetailSkeleton() {
    Column(modifier = Modifier.padding(16.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant)))
        )
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .height(24.dp)
                .fillMaxWidth(0.5f)
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant)))
        )
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .height(14.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant)))
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .height(14.dp)
                .fillMaxWidth(0.8f)
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant)))
        )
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
                OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(50)) {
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


