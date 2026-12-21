package com.aria.stream

import android.content.Context
import com.aria.stream.ui.viewmodel.ContinueWatchingStore
import com.aria.stream.ui.viewmodel.SubtitleParser
import com.aria.stream.utils.BoundedCache
import com.aria.stream.utils.BoundedSet
import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.JsonPrefsBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * Phase A stability guards: the silent logic whose failure used to mean lost
 * local data, leaked signed links, unbounded memory or broken subtitles.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StabilityPhaseATest {

    @Test
    fun boundedCacheEvictsLeastRecentlyUsed() {
        val cache = BoundedCache<String, Int>(3)
        cache["a"] = 1
        cache["b"] = 2
        cache["c"] = 3
        assertEquals(1, cache["a"]) // a is now most recently used
        cache["d"] = 4

        assertEquals(3, cache.size)
        assertEquals(listOf("c", "a", "d"), cache.keysSnapshot())
        assertFalse(cache.containsKey("b"))
    }

    @Test
    fun boundedSetKeepsOnlyNewestIds() {
        val ids = BoundedSet<String>(2)
        ids.add("one")
        ids.add("two")
        ids.add("three")

        assertEquals(2, ids.size)
        assertFalse(ids.contains("one"))
        assertTrue(ids.contains("three"))
        ids.remove("three")
        assertFalse(ids.contains("three"))
    }

    @Test
    fun corruptPrefsJsonIsPreservedBeforeEmptySave() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences(
            "phase_a_corrupt_test_${System.nanoTime()}",
            Context.MODE_PRIVATE
        )
        val corrupt = "[{\"id\":"
        prefs.edit().putString("continue_watching_v1", corrupt).commit()

        val store = ContinueWatchingStore(prefs)
        assertTrue(store.continueWatching.value.isEmpty())
        assertEquals(
            corrupt,
            prefs.getString(JsonPrefsBackup.backupKey("continue_watching_v1"), null)
        )

        // The next ordinary save may replace the live value, but it must not
        // destroy the only copy of what was there before the decode failure.
        store.replace(emptyList())
        assertEquals("[]", prefs.getString("continue_watching_v1", null))
        assertEquals(
            corrupt,
            prefs.getString(JsonPrefsBackup.backupKey("continue_watching_v1"), null)
        )
    }

    @Test
    fun reportTextStripsUrlQueriesAndFragments() {
        val text = "failed https://cdn.example.com/movie.mp4?token=secret&x=1#part " +
            "and http://host.test/a/b?sig=abc done"

        assertEquals(
            "failed https://cdn.example.com/movie.mp4 and http://host.test/a/b done",
            CrashReporter.sanitizeReportText(text)
        )
    }

    @Test
    fun subtitleParserReadsSrtAndVtt() {
        val dir = Files.createTempDirectory("aria-subtitle-test").toFile()
        try {
            val srt = File(dir, "sample.srt").apply {
                writeText(
                    """
                    1
                    00:00:01,000 --> 00:00:03,500
                    First line

                    2
                    00:00:04.000 --> 00:00:05.250
                    Second line
                    """.trimIndent()
                )
            }
            val vtt = File(dir, "sample.vtt").apply {
                writeText(
                    """
                    WEBVTT

                    00:01.000 --> 00:03.000 align:start
                    <i>Styled</i> line
                    """.trimIndent()
                )
            }

            val srtLines = SubtitleParser.parseBlock(srt)
            assertEquals(2, srtLines.size)
            assertEquals(1_000L, srtLines[0].startTime)
            assertEquals(3_500L, srtLines[0].endTime)
            assertEquals("Second line", srtLines[1].text)

            val vttLines = SubtitleParser.parseBlock(vtt)
            assertEquals(1, vttLines.size)
            assertEquals(1_000L, vttLines[0].startTime)
            assertEquals("Styled line", vttLines[0].text)
        } finally {
            dir.deleteRecursively()
        }
    }
}
