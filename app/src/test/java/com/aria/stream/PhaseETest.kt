package com.aria.stream

import com.aria.stream.ui.components.player.PLAYER_BACK_BUFFER_MS
import com.aria.stream.ui.components.player.PLAYER_PROGRESS_SAVE_INTERVAL_MS
import com.aria.stream.ui.components.player.playerTickerDelayMs
import com.aria.stream.ui.components.player.portraitVideoContainerAspect
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.components.player.PlayPauseToggleAction
import com.aria.stream.ui.components.player.playPauseToggleAction
import com.aria.stream.ui.viewmodel.stripVolatileDownloadFields
import com.aria.stream.ui.viewmodel.SubtitleLine
import com.aria.stream.ui.viewmodel.activeSubtitleTextAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Phase E guards: the player ticker only wakes as often as what needs the
 * position, progress saves are less frequent (pause/exit still save exactly),
 * and the subtitle lookup is a binary search that agrees with the old scan.
 */
class PhaseETest {

    @Test
    fun tickerIsPromptOnlyWhenControlsOrSubtitlesNeedThePosition() {
        assertEquals(500L, playerTickerDelayMs(controlsVisible = true, subtitlesVisible = false))
        assertEquals(500L, playerTickerDelayMs(controlsVisible = false, subtitlesVisible = true))
        assertEquals(500L, playerTickerDelayMs(controlsVisible = true, subtitlesVisible = true))
        // Controls hidden and no subtitles: half the wake-ups of before.
        assertEquals(1_000L, playerTickerDelayMs(controlsVisible = false, subtitlesVisible = false))
    }

    @Test
    fun portraitContainerFollowsTheVideoShape() {
        // Unknown size keeps 16:9; landscape shapes pass through.
        assertEquals(
            16f / 9f,
            portraitVideoContainerAspect(null, 360f, 740f),
            0.001f
        )
        assertEquals(
            4f / 3f,
            portraitVideoContainerAspect(4f / 3f, 360f, 740f),
            0.001f
        )
        // A vertical 9:16 video on a 360x740 phone: the container is
        // capped at 80% of the screen height, so it is tall and
        // nearly full width instead of a small picture in a 16:9 box.
        val vertical = portraitVideoContainerAspect(9f / 16f, 360f, 740f)
        assertEquals(360f / (740f * 0.80f), vertical, 0.001f)
        assertTrue(360f / vertical > 500f)
        // A near-square video keeps its own shape under the cap.
        assertEquals(
            0.9f,
            portraitVideoContainerAspect(0.9f, 360f, 740f),
            0.001f
        )
    }

    @Test
    fun backBufferCoversARewindFromMemory() {
        // At least two ten-second rewinds stay in memory instead of
        // loading again, without growing without bound on a small
        // phone.
        assertTrue(PLAYER_BACK_BUFFER_MS >= 20_000)
        assertTrue(PLAYER_BACK_BUFFER_MS <= 60_000)
    }

    @Test
    fun progressSaveIntervalIsTenSeconds() {
        assertEquals(10_000L, PLAYER_PROGRESS_SAVE_INTERVAL_MS)
    }

    @Test
    fun playPauseToggleFollowsIntentNotAudibility() {
        // Buffering toward playback: intent is play, so a tap pauses.
        assertEquals(
            PlayPauseToggleAction.PAUSE,
            playPauseToggleAction(playWhenReady = true)
        )
        assertEquals(
            PlayPauseToggleAction.PLAY,
            playPauseToggleAction(playWhenReady = false)
        )
    }

    @Test
    fun strippedDownloadsIgnoreProgressTicksButNotStatus() {
        fun row(progress: Int, status: String) = DownloadEntity(
            id = "42-s1-e1",
            mediaId = "42",
            title = "Work",
            posterPath = "/poster.jpg",
            mediaType = "tv",
            season = 1,
            episode = 1,
            progress = progress,
            status = status,
            localFilePath = "/downloads/42-s1-e1.mp4",
            downloadedBytes = progress * 1_000L,
            totalBytes = 100_000L,
            downloadSpeed = "1 MB/s",
            addedAt = 1_000L
        )
        // A progress-only tick strips to the same list, so the player
        // root collecting it does not recompose.
        assertEquals(
            stripVolatileDownloadFields(listOf(row(10, "downloading"))),
            stripVolatileDownloadFields(listOf(row(11, "downloading")))
        )
        // A real change still comes through.
        assertNotEquals(
            stripVolatileDownloadFields(listOf(row(10, "downloading"))),
            stripVolatileDownloadFields(listOf(row(10, "completed")))
        )
    }

    @Test
    fun subtitleLookupMatchesLinearScan() {
        val lines = (0 until 2_000).map { i ->
            val start = i * 3_000L
            SubtitleLine(start, start + 2_000L, "line $i")
        }
        fun linear(timeMs: Long): String =
            lines.find { timeMs in it.startTime..it.endTime }?.text ?: ""

        assertEquals("", activeSubtitleTextAt(emptyList(), 1_000L))
        assertEquals("", activeSubtitleTextAt(lines, -1L))
        val random = Random(42)
        repeat(5_000) {
            val time = random.nextLong(-1_000L, 6_100_000L)
            assertEquals("at $time", linear(time), activeSubtitleTextAt(lines, time))
        }
        // Exact boundaries of a line.
        assertEquals("line 10", activeSubtitleTextAt(lines, 30_000L))
        assertEquals("line 10", activeSubtitleTextAt(lines, 32_000L))
        assertEquals("", activeSubtitleTextAt(lines, 32_001L))
    }

    @Test
    fun subtitleLookupKeepsLongLineUnderShortOverlap() {
        val lines = listOf(
            SubtitleLine(0L, 10_000L, "long"),
            SubtitleLine(2_000L, 3_000L, "short"),
            SubtitleLine(12_000L, 13_000L, "later")
        )
        assertEquals("long", activeSubtitleTextAt(lines, 1_000L))
        assertTrue(activeSubtitleTextAt(lines, 2_500L).isNotEmpty())
        // After the short line ends the long one is still covering.
        assertEquals("long", activeSubtitleTextAt(lines, 5_000L))
        assertEquals("", activeSubtitleTextAt(lines, 11_000L))
        assertEquals("later", activeSubtitleTextAt(lines, 12_500L))
    }
}
