package com.aria.stream.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The one "nothing here yet" placeholder. Without [title] and [icon] it is
 * the plain centred line most screens showed; with them it is the richer
 * form (icon in a tinted circle, a bold title, then the message) the
 * downloads and subtitles screens showed. The parameters carry each
 * screen's existing sizes and colours, so adopting this does not restyle
 * any screen.
 */
@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    title: String? = null,
    icon: ImageVector? = null,
    iconSize: Dp = 38.dp,
    messageStyle: TextStyle? = null,
    messageColor: Color? = null,
    titleMessageSpacing: Dp = 6.dp
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (title == null && icon == null) {
            Text(
                text = message,
                style = messageStyle ?: MaterialTheme.typography.bodyMedium,
                color = messageColor
                    ?: MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
        } else {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(iconSize),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
                if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(titleMessageSpacing))
                }
                Text(
                    text = message,
                    style = messageStyle ?: MaterialTheme.typography.bodySmall,
                    color = messageColor
                        ?: MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

/**
 * True only once [isEmpty] has stayed true for a beat (1.4.1). Local lists
 * start as emptyList before Room answers, so the empty state used to flash
 * on every open even when the list was full. Callers show nothing (or a
 * skeleton) until this settles.
 */
@androidx.compose.runtime.Composable
fun rememberSettledEmpty(isEmpty: Boolean, delayMillis: Long = 400L): Boolean {
    var settled by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(isEmpty) {
        if (isEmpty) {
            kotlinx.coroutines.delay(delayMillis)
            settled = true
        } else {
            settled = false
        }
    }
    return isEmpty && settled
}
