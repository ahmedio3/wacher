package com.aria.stream.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.aria.stream.BuildConfig
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily

/**
 * The version line at the bottom of the settings screens.
 *
 * It is written once here so the two settings pages cannot drift apart, it stays
 * fully Latin, and the number comes from BuildConfig.VERSION_NAME, so it follows
 * versionName in build.gradle.kts instead of being typed by hand.
 */
@Composable
fun AppVersionLabel(modifier: Modifier = Modifier) {
    Text(
        text = "ARIA • version ${BuildConfig.VERSION_NAME}",
        modifier = modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontSize = 11.sp,
        fontFamily = JetBrainsMonoFontFamily,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
    )
}
