package com.aria.stream.ui.components.detail

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.rememberPressState

import com.aria.stream.ui.components.pressFeedback

import com.aria.stream.ui.components.floatingMaterial

import com.aria.stream.ui.components.PressTier

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.formatRating
import com.aria.stream.utils.isLatinText
import com.aria.stream.ui.components.pressCombinedClickable

/**
 * The header every detail page opens with: the full-width backdrop with its
 * gradient, the centred title (long-press copies it), the year / rating /
 * meta badges, and the genre chips. The TMDB movie and TV pages and the
 * MovieBox page each carried their own copy of this; the parameters are
 * exactly the places those copies differed — backdrop height, the centred
 * poster only MovieBox shows, whether the backdrop hides while the player
 * runs, genre alignment, and the star glyph — so no page changes shape.
 * Everything below the genres (actions, story, episodes) is [content],
 * inside the same padded column the copies used.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailHeader(
    backdropUrl: String,
    title: String,
    year: String?,
    rating: Double,
    metaText: String,
    copyText: String = title,
    certification: String? = null,
    genres: List<String> = emptyList(),
    /** When set, genre chips are tappable and report the tapped tag. */
    onGenreClick: ((String) -> Unit)? = null,
    showBackdrop: Boolean = true,
    backdropHeight: Dp = 290.dp,
    centerPosterUrl: String? = null,
    genresCentered: Boolean = true,
    starIcon: ImageVector = AriaIcons.Star,
    content: @Composable ColumnScope.() -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val haptics = rememberAriaHaptics()
    val context = LocalContext.current

    if (showBackdrop) {
        // Full-width backdrop; the gradient is functional, keeping the title readable.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(backdropHeight)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = backdropUrl,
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
            if (centerPosterUrl != null) {
                AsyncImage(
                    model = centerPosterUrl,
                    contentDescription = title,
                    modifier = Modifier
                        .width(110.dp)
                        .height(160.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(2.dp, Color.White, RoundedCornerShape(16.dp))
                        .align(Alignment.BottomCenter),
                    contentScale = ContentScale.Crop
                )
            }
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
            text = title,
            modifier = Modifier.pressCombinedClickable(tier = PressTier.Medium,
                onClick = {},
                onLongClick = {
                    haptics(AriaHaptic.LongPress)
                    clipboardManager.setText(AnnotatedString(copyText))
                    Toast.makeText(context, "تم نسخ الاسم", Toast.LENGTH_SHORT).show()
                }
            ),
            style = MaterialTheme.typography.displaySmall.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = if (isLatinText(title)) JetBrainsMonoFontFamily else null,
                textDirection = if (isLatinText(title)) TextDirection.Ltr else TextDirection.Unspecified
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Badges row: Year | Rating | Meta | Certification
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = year ?: "مجهول",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = if (isLatinText(year ?: "")) JetBrainsMonoFontFamily else null,
                    textDirection = if (isLatinText(year ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                )
            )
            // Unrated works show no star at all instead of «0.0».
            if (rating > 0.0) {
            Text(
                text = "•",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = starIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = formatRating(rating),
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
            }
            Text(
                text = metaText,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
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

        // Genre chips. The TMDB pages centre them and always reserve the
        // space below; the MovieBox page aligns them to the end and only
        // when there are genres at all.
        if (genresCentered) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                genres.filter { it.isNotBlank() }.distinct().forEach { genre -> GenreChip(genre, onGenreClick) }
            }
            Spacer(modifier = Modifier.height(20.dp))
        } else if (genres.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)
            ) {
                items(genres.filter { it.isNotBlank() }.distinct(), key = { it }) { genre -> GenreChip(genre, onGenreClick) }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }

        content()
    }
}

/** One genre chip, as the detail headers draw it. */
@Composable
internal fun GenreChip(name: String, onClick: ((String) -> Unit)? = null) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (onClick != null) {
                    Modifier
                        .touchTargetAtLeast(44.dp)
                        .pressCombinedClickable(
                            tier = PressTier.Medium,
                            onClick = { onClick(name) },
                            onLongClick = {}
                        )
                } else Modifier
            )
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = name,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Medium,
                fontFamily = if (isLatinText(name)) JetBrainsMonoFontFamily else null,
                textDirection = if (isLatinText(name)) TextDirection.Ltr else TextDirection.Unspecified
            )
        )
    }
}

/**
 * The floating back button both detail screens place over the backdrop,
 * with the same refined border. [modifier] carries the placement
 * (alignment, status-bar padding) from the screen that hosts it.
 */
@Composable
fun DetailBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        val (backInteraction, backPressed) = rememberPressState()
        IconButton(
            interactionSource = backInteraction,
            onClick = onClick,
            modifier = Modifier
                .size(40.dp)
                .pressFeedback(backPressed, PressTier.Small)
                .floatingMaterial(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                .touchTargetAtLeast(44.dp)
        ) {
            Icon(
                imageVector = AriaIcons.ChevronRight,
                contentDescription = "رجوع",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}
