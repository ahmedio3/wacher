package com.aria.stream.ui.components.detail

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.pressClickable

/** Where the episode he stopped on sits, relative to what is on screen. */
enum class ResumeDirection { Up, Down, Left, Right }

/** Whether the resume row itself is on screen, and which way the button points. */
data class ResumePlacement(
    val rowOnScreen: Boolean,
    val direction: ResumeDirection
)

/**
 * Decides the resume button's arrow and whether it is needed at all.
 *
 * A different season points sideways: right for an earlier season, left for a
 * later one. In the shown season the arrow follows the row: up when he has
 * scrolled past it, down when it is still below. A row only partly on screen
 * counts by how much of it shows, with a dead band (show again below 35%
 * visible, hide above 60%) so the button does not flicker while the row sits
 * on the edge of the viewport. Returns null when the row's place is not known
 * yet (the season is still loading), so the caller keeps the last answer
 * instead of guessing an arrow.
 */
fun resumePlacement(
    resumeSeason: Int,
    selectedSeason: Int,
    rowTop: Float?,
    rowHeight: Float,
    viewportTop: Float,
    viewportBottom: Float,
    beyondWindow: ResumeDirection? = null,
    wasOnScreen: Boolean = false
): ResumePlacement? {
    if (resumeSeason != selectedSeason) {
        return ResumePlacement(
            rowOnScreen = false,
            direction = if (resumeSeason < selectedSeason) {
                ResumeDirection.Right
            } else {
                ResumeDirection.Left
            }
        )
    }
    if (beyondWindow != null) {
        return ResumePlacement(rowOnScreen = false, direction = beyondWindow)
    }
    val top = rowTop ?: return null
    if (rowHeight <= 0f || viewportBottom <= viewportTop) return null
    val bottom = top + rowHeight
    val visibleHeight = (minOf(bottom, viewportBottom) - maxOf(top, viewportTop))
        .coerceAtLeast(0f)
    val visibleFraction = visibleHeight / rowHeight
    val onScreen = when {
        visibleFraction >= 0.6f -> true
        visibleFraction <= 0.35f -> false
        else -> wasOnScreen
    }
    val direction = when {
        bottom <= viewportTop -> ResumeDirection.Up
        top >= viewportBottom -> ResumeDirection.Down
        // Partly on screen but not enough of it: point at the hidden part.
        top < viewportTop -> ResumeDirection.Up
        else -> ResumeDirection.Down
    }
    return ResumePlacement(rowOnScreen = onScreen, direction = direction)
}

/**
 * The floating «أكمل من حيث توقفت» capsule, shared by the series page and the
 * downloaded-series page so the two cannot drift apart. It only shows while
 * the episode it points at is off screen; the arrow turns to face that
 * episode (one down-chevron rotated, so right and left stay physical in RTL
 * instead of being mirrored). The press feedback wraps the whole capsule —
 * background included — so the fill can never separate from the text.
 */
@Composable
fun ResumeEpisodeButton(
    visible: Boolean,
    direction: ResumeDirection,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 } +
            scaleIn(tween(220), initialScale = 0.92f),
        exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 } +
            scaleOut(tween(180), targetScale = 0.92f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .shadow(10.dp, RoundedCornerShape(50))
                .pressClickable { if (!loading) onClick() }
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedContent(
                targetState = if (loading) null else direction,
                transitionSpec = {
                    (fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.7f))
                        .togetherWith(fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.7f))
                },
                label = "resume_arrow"
            ) { state ->
                if (state == null) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(
                                when (state) {
                                    ResumeDirection.Down -> 0f
                                    ResumeDirection.Up -> 180f
                                    ResumeDirection.Right -> -90f
                                    ResumeDirection.Left -> 90f
                                }
                            )
                    )
                }
            }
            Text(
                text = "أكمل من حيث توقفت",
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
