package com.aria.stream.ui.components.detail

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.screens.PendingShare
import com.aria.stream.utils.formatRating

import com.aria.stream.ui.components.AriaIcons
import android.widget.Toast
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.data.remote.TmdbMovieDetails
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.isLatinText

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MovieDetailContent(
    movie: TmdbMovieDetails,
    certification: String? = null,
    similarShows: List<TmdbMediaItem> = emptyList(),
    viewModel: MovieViewModel,
    isPlayerPlaying: Boolean,
    onPlayClick: () -> Unit,
    onDownloadClick: (String, String, String, String) -> Unit,
    onNavigateToDetails: (Int, String) -> Unit = { _, _ -> },
    onOpenSimilar: () -> Unit = {},
    likeAction: (@Composable () -> Unit)? = null
) {
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    var pendingSimilarShare by remember { mutableStateOf<PendingShare?>(null) }
    val backupUrl = "https://image.tmdb.org/t/p/w780${movie.backdropPath ?: movie.posterPath}"

    Column {
        if (!isPlayerPlaying) {
            // Full-width backdrop; the gradient is functional, keeping the title readable.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = backupUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background)
                            )
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Titles and Meta row
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = movie.title ?: "فيلم سينمائي",
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = {
                        clipboardManager.setText(AnnotatedString(movie.title ?: ""))
                        Toast.makeText(context, "تم نسخ الاسم", Toast.LENGTH_SHORT).show()
                    }
                ),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = if (isLatinText(movie.title ?: "")) JetBrainsMonoFontFamily else null,
                    textDirection = if (isLatinText(movie.title ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                ),
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Badges row: Year | Rating | Duration | Certification
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = movie.releaseDate?.take(4) ?: "مجهول",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = if (isLatinText(movie.releaseDate?.take(4) ?: "")) JetBrainsMonoFontFamily else null,
                        textDirection = if (isLatinText(movie.releaseDate?.take(4) ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                    )
                )
                Text(
                    text = "•",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = AriaIcons.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = formatRating(movie.voteAverage ?: 0.0),
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            textDirection = TextDirection.Ltr
                        )
                    )
                }
                Text(
                    text = "•",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                Text(
                    text = com.aria.stream.utils.ArabicPlural.minutes(movie.runtime ?: 120),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (certification != null) {
                    Text(
                        text = "•",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                            Text(
                                text = certification,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr)
                            )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Genre chips
            FlowGenresRow(genres = movie.genres ?: emptyList())

            Spacer(modifier = Modifier.height(20.dp))

            // iOS Play and Download Button Bars
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Direct Play Button (Main iOS fill)
                Button(
                    onClick = onPlayClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(imageVector = AriaIcons.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                        Text("مشاهدة الآن", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }

                // Offline download action
                IconButton(
                    onClick = {
                        onDownloadClick(
                            movie.id.toString(),
                            movie.title ?: "",
                            movie.posterPath ?: "",
                            "movie"
                        )
                    },
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = AriaIcons.Download,
                        contentDescription = "تنزيل المشاهدة أوفلاين",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp)
                    )
                }

                likeAction?.invoke()
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Overviews block, with the similar-shows entry on its heading row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "قصة الفيلم",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Right,
                    modifier = Modifier.weight(1f)
                )
                SimilarShowsChip(onClick = onOpenSimilar)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (movie.overview.isNullOrEmpty()) "لا يتوفر نص القصة باللغة العربية حالياً." else movie.overview,
                style = MaterialTheme.typography.bodyMedium.copy(
                    lineHeight = 22.sp,
                    fontFamily = if (isLatinText(movie.overview ?: "")) JetBrainsMonoFontFamily else null,
                    textDirection = if (isLatinText(movie.overview ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                ),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                textAlign = if (isLatinText(movie.overview ?: "")) TextAlign.Left else TextAlign.Right,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Cast row
            val castList = movie.credits?.cast ?: emptyList()
            if (castList.isNotEmpty()) {
                Text(
                    text = "طاقم العمل",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    items(castList.take(10)) { cast ->
                        CastCompactCircleCard(cast)
                    }
                }
            }

            // Similar Shows
            if (similarShows.isNotEmpty()) {
                Spacer(modifier = Modifier.height(28.dp))
                Text(
                    text = "عروض مشابهة",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                ShowsHorizontalRow(
                    shows = similarShows,
                    onItemClick = onNavigateToDetails,
                    isInMyList = { show -> watchlistItems.any { it.id == show.id.toString() } },
                    onToggleMyList = { show ->
                        viewModel.toggleWatchlist(
                            show.id.toString(),
                            show.title ?: show.name ?: "",
                            show.posterPath ?: "",
                            show.mediaType ?: "movie",
                            show.voteAverage ?: 0.0
                        )
                    },
                    onShare = { show ->
                        pendingSimilarShare = PendingShare(
                            show.title ?: show.name ?: "",
                            show.id.toString(),
                            show.mediaType ?: "movie"
                        )
                    }
                )
                pendingSimilarShare?.let { shareItem ->
                    ShowShareSheet(
                        visible = true,
                        title = shareItem.title,
                        id = shareItem.id,
                        mediaType = shareItem.mediaType,
                        onDismiss = { pendingSimilarShare = null },
                        onNativeShare = { url ->
                            shareShowUrl(context, shareItem.title, url)
                            pendingSimilarShare = null
                        }
                    )
                }
            }

        }
    }
}
