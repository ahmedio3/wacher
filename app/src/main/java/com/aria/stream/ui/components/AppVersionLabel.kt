package com.aria.stream.ui.components

import androidx.compose.foundation.layout.Column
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
 * It is written once here so the two settings pages cannot drift apart, and
 * the number comes from BuildConfig.VERSION_NAME, so it follows the version
 * ladder in build.gradle.kts instead of being typed by hand. A beta build
 * says so and names its branch, so the exact build on the device is never
 * in doubt; a release build shows the plain version only.
 */
@Composable
fun AppVersionLabel(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "ARIA • version ${BuildConfig.VERSION_NAME}",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
        if (BuildConfig.IS_BETA) {
            Text(
                text = "نسخة تجريبية • ${BuildConfig.BETA_BRANCH}",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
        }
    }
}
