package com.aistudio.cinemios.fxtyr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.cinemios.fxtyr.ui.components.AppMenuCapsule
import com.aistudio.cinemios.fxtyr.ui.components.AppMenuItem
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import com.aistudio.cinemios.fxtyr.ui.components.detail.DetailCapsuleAction
import com.aistudio.cinemios.fxtyr.data.local.SubtitleDownloadEntity
import com.aistudio.cinemios.fxtyr.ui.screens.SubtitleWork
import com.aistudio.cinemios.fxtyr.ui.screens.SubtitleWorkCard
import com.aistudio.cinemios.fxtyr.ui.screens.groupSubtitlesByWork
import com.aistudio.cinemios.fxtyr.ui.theme.FloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.theme.LocalFloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the detail-page capsule on the real dark theme with fixed data, so the
 * screens can be looked at without a device. Nothing here touches the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [34])
class AppMenuScreenshotsTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val menuItems = listOf(
    AppMenuItem("عرض البوستر", Icons.Outlined.Image, {}),
    AppMenuItem("عرض الغلاف", Icons.Outlined.Landscape, {}),
    AppMenuItem("تخصيص النتيجة", Icons.Outlined.SyncAlt, {}),
    AppMenuItem("تحميل الترجمة", IosIcons.ClosedCaptions, {}),
    AppMenuItem("إزالة من قائمة المشاهدة", Icons.Outlined.Delete, {}, destructive = true)
  )

  @Test
  fun dark_closed() {
    composeTestRule.setContent { DetailHeaderScene(dark = true) }
    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/dark_closed.png")
  }

  @Test
  fun dark_open() {
    composeTestRule.setContent { DetailHeaderScene(dark = true) }
    composeTestRule.onNodeWithContentDescription("المزيد").performClick()
    composeTestRule.mainClock.advanceTimeBy(800)
    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/dark_open.png")
  }

  @Test
  fun light_closed() {
    composeTestRule.setContent { DetailHeaderScene(dark = false) }
    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/light_closed.png")
  }

  @Test
  fun light_open() {
    composeTestRule.setContent { DetailHeaderScene(dark = false) }
    composeTestRule.onNodeWithContentDescription("المزيد").performClick()
    composeTestRule.mainClock.advanceTimeBy(800)
    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/light_open.png")
  }

  /** The two choices of the "لون القوائم العائمة" setting, side by side. */
  @Test
  fun light_open_white() {
    composeTestRule.setContent {
      DetailHeaderScene(dark = false, menuStyle = FloatingMenuStyle.White)
    }
    composeTestRule.onNodeWithContentDescription("المزيد").performClick()
    composeTestRule.mainClock.advanceTimeBy(800)
    composeTestRule.onRoot()
      .captureRoboImage(filePath = "src/test/screenshots/light_open_white.png")
  }

  @Test
  fun light_open_back_button() {
    composeTestRule.setContent {
      DetailHeaderScene(dark = false, menuStyle = FloatingMenuStyle.LikeBackButton)
    }
    composeTestRule.onNodeWithContentDescription("المزيد").performClick()
    composeTestRule.mainClock.advanceTimeBy(800)
    composeTestRule.onRoot()
      .captureRoboImage(filePath = "src/test/screenshots/light_open_back.png")
  }


  /** The downloaded-subtitles page: one card per title, collapsed and open. */
  @Test
  fun subtitles_collapsed() {
    composeTestRule.setContent { SubtitlesScene(expanded = false) }
    composeTestRule.onRoot()
      .captureRoboImage(filePath = "src/test/screenshots/subtitles_collapsed.png")
  }

  @Test
  fun subtitles_expanded() {
    composeTestRule.setContent { SubtitlesScene(expanded = true) }
    composeTestRule.onRoot()
      .captureRoboImage(filePath = "src/test/screenshots/subtitles_expanded.png")
  }

  private fun subtitleRows(): List<SubtitleDownloadEntity> {
    val day = 1_765_660_800_000L
    return listOf(
      SubtitleDownloadEntity(
        id = "1-s1e1-ar-subdl", tmdbId = "1396", title = "Breaking Bad S1E1", mediaType = "tv",
        posterPath = "", season = 1, episode = 1, language = "العربية", languageCode = "ar",
        source = "SubDL", localFilePath = "/data/subtitles/1-s1e1-ar.srt",
        downloadedAt = day
      ),
      SubtitleDownloadEntity(
        id = "1-s1e1-en-opensubtitles", tmdbId = "1396", title = "Breaking Bad S1E1", mediaType = "tv",
        posterPath = "", season = 1, episode = 1, language = "English", languageCode = "en",
        source = "OpenSubtitles", localFilePath = "/data/subtitles/1-s1e1-en.srt",
        downloadedAt = day + 3_600_000L
      ),
      SubtitleDownloadEntity(
        id = "1-s1e2-ar-mirai", tmdbId = "1396", title = "Breaking Bad S1E2", mediaType = "tv",
        posterPath = "", season = 1, episode = 2, language = "العربية", languageCode = "ar",
        source = "Mirai", localFilePath = "/data/subtitles/1-s1e2-ar.srt",
        downloadedAt = day + 7_200_000L
      ),
      SubtitleDownloadEntity(
        id = "2-movie-ar-subf2m", tmdbId = "27205", title = "Inception", mediaType = "movie",
        posterPath = "", language = "العربية", languageCode = "ar",
        source = "subf2m", localFilePath = "/data/subtitles/2-ar.srt",
        downloadedAt = day + 10_800_000L
      )
    )
  }

  @Composable
  private fun SubtitlesScene(expanded: Boolean) {
    val works: List<SubtitleWork> = groupSubtitlesByWork(subtitleRows())
    MyApplicationTheme(darkTheme = false) {
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
        ) {
          androidx.compose.foundation.layout.Column(
            modifier = Modifier
              .fillMaxSize()
              .statusBarsPadding()
              .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
          ) {
            Text(
              text = "الترجمات المحملة",
              fontSize = 20.sp,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onBackground
            )
            works.forEachIndexed { index, work ->
              SubtitleWorkCard(
                work = work,
                expanded = expanded && index == 0,
                onToggle = {},
                onDeleteWork = {},
                onDeleteOne = {}
              )
            }
          }
        }
      }
    }
  }

  /** The top of a detail page: poster gradient, back button, and the capsule. */
  @Composable
  private fun DetailHeaderScene(
    dark: Boolean = true,
    menuStyle: FloatingMenuStyle = FloatingMenuStyle.White
  ) {
    MyApplicationTheme(darkTheme = dark) {
      CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalFloatingMenuStyle provides menuStyle
      ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(MaterialTheme.colorScheme.background)
      ) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .height(360.dp)
            .background(
              Brush.verticalGradient(
                listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.background)
              )
            )
        )
        Box(
          modifier = Modifier
            .align(Alignment.TopStart)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = IosIcons.ChevronRight,
            contentDescription = "رجوع",
            tint = MaterialTheme.colorScheme.onBackground
          )
        }
        var menuExpanded by remember { mutableStateOf(false) }
        AppMenuCapsule(
          items = menuItems,
          expanded = menuExpanded,
          onExpandedChange = { menuExpanded = it },
          modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
          DetailCapsuleAction(
            icon = IosIcons.Share,
            contentDescription = "مشاركة العرض",
            tint = MaterialTheme.colorScheme.onBackground,
            onClick = {}
          )
          DetailCapsuleAction(
            icon = IosIcons.ClosedCaptions,
            contentDescription = "تحميل ترجمة",
            tint = MaterialTheme.colorScheme.onBackground,
            onClick = {}
          )
          DetailCapsuleAction(
            icon = IosIcons.Bookmark,
            contentDescription = "قائمة المشاهدة",
            tint = MaterialTheme.colorScheme.onBackground,
            onClick = {}
          )
        }
        }
      }
    }
  }
}
