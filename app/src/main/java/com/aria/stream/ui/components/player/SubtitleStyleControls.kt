package com.aria.stream.ui.components.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.AriaIconButton

/** The three subtitle look settings, the same in both orientations. */
object SubtitleStyleLimits {
    const val MIN_SIZE = 14f
    const val MAX_SIZE = 32f
    const val SIZE_STEP = 2f
    const val MIN_OFFSET = -400f
    const val MAX_OFFSET = 400f
    val WEIGHTS = listOf(300, 400, 500, 600, 700, 800)
    const val DEFAULT_WEIGHT = 500
}

/** Arabic names for the weight steps, so the row reads as a word, not a number. */
fun subtitleWeightName(weight: Int): String = when {
    weight <= 300 -> "رفيع"
    weight <= 400 -> "عادي"
    weight <= 500 -> "متوسط"
    weight <= 600 -> "نصف عريض"
    weight <= 700 -> "عريض"
    else -> "أعرض"
}

/**
 * Size, vertical position and weight, drawn the same way in the portrait tab and
 * the landscape drawer. Both used to have a different pair of these and neither
 * had all three.
 *
 * The position number is positive downwards, so the button labelled +10 and the
 * number under it agree with the direction the subtitle actually moves.
 */
@Composable
fun SubtitleStyleControls(
    sizeSp: Float,
    yOffsetDp: Float,
    weight: Int,
    onSizeChange: (Float) -> Unit,
    onYOffsetChange: (Float) -> Unit,
    onWeightChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onBackground
) {
    val accent = MaterialTheme.colorScheme.primary

    Column(modifier = modifier.fillMaxWidth()) {
        // Size
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("حجم الخط", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = textColor)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AriaIconButton(
                    onClick = {
                        onSizeChange(
                            (sizeSp - SubtitleStyleLimits.SIZE_STEP)
                                .coerceAtLeast(SubtitleStyleLimits.MIN_SIZE)
                        )
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Text("A-", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = accent)
                }
                Text(
                    text = "${sizeSp.toInt()} sp",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(52.dp)
                )
                AriaIconButton(
                    onClick = {
                        onSizeChange(
                            (sizeSp + SubtitleStyleLimits.SIZE_STEP)
                                .coerceAtMost(SubtitleStyleLimits.MAX_SIZE)
                        )
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Text("A+", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = accent)
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // Vertical position: the number grows downwards, and so do the buttons.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("موضع الترجمة", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = textColor)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AriaIconButton(
                    onClick = {
                        onYOffsetChange(
                            (yOffsetDp - 10f).coerceAtLeast(SubtitleStyleLimits.MIN_OFFSET)
                        )
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    // Raising the subtitle reads as +10, lowering it as -10: the
                    // number and the two buttons share that one direction.
                    Text("+10", fontSize = 10.sp, color = accent)
                }
                AriaIconButton(
                    onClick = {
                        onYOffsetChange(
                            (yOffsetDp - 1f).coerceAtLeast(SubtitleStyleLimits.MIN_OFFSET)
                        )
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Default.ArrowUpward,
                        contentDescription = "أعلى",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = "${(-yOffsetDp).toInt()}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(38.dp)
                )
                AriaIconButton(
                    onClick = {
                        onYOffsetChange(
                            (yOffsetDp + 1f).coerceAtMost(SubtitleStyleLimits.MAX_OFFSET)
                        )
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Default.ArrowDownward,
                        contentDescription = "أسفل",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AriaIconButton(
                    onClick = {
                        onYOffsetChange(
                            (yOffsetDp + 10f).coerceAtMost(SubtitleStyleLimits.MAX_OFFSET)
                        )
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Text("-10", fontSize = 10.sp, color = accent)
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // Weight
        val weights = SubtitleStyleLimits.WEIGHTS
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("وزن الخط", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = textColor)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AriaIconButton(
                    onClick = {
                        val idx = weights.indexOf(weight).let { if (it < 0) 2 else it }
                        onWeightChange(weights[(idx - 1).coerceAtLeast(0)])
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Text("أ-", fontWeight = FontWeight.Light, fontSize = 13.sp, color = accent)
                }
                Text(
                    text = subtitleWeightName(weight),
                    fontSize = 13.sp,
                    fontWeight = FontWeight(weight.coerceIn(100, 900)),
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(70.dp)
                )
                AriaIconButton(
                    onClick = {
                        val idx = weights.indexOf(weight).let { if (it < 0) 2 else it }
                        onWeightChange(weights[(idx + 1).coerceAtMost(weights.lastIndex)])
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Text("أ+", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = accent)
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}
