package com.aria.stream.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionHostTest {

    @Test
    fun `search mode round trips the provider name`() {
        assertEquals("ext:Anime3rb", ExtensionHost.searchModeFor("Anime3rb"))
        assertEquals("Anime3rb", ExtensionHost.providerFromMode("ext:Anime3rb"))
        assertNull(ExtensionHost.providerFromMode("tmdb"))
        assertNull(ExtensionHost.providerFromMode("moviebox"))
        assertNull(ExtensionHost.providerFromMode("ext:"))
        assertTrue(ExtensionHost.isExtensionMode("ext:Anime3rb"))
    }

    @Test
    fun `operation guard rejects a duplicate until the first ends`() {
        val name = "guard-test-${System.nanoTime()}"
        assertTrue(ExtensionHost.tryBeginOperation(name))
        assertTrue(name in ExtensionHost.operations.value)
        // A second install/toggle/uninstall for the same extension
        // (for example after leaving and re-entering the page) is
        // refused while the first is still in flight.
        assertFalse(ExtensionHost.tryBeginOperation(name))
        ExtensionHost.endOperation(name)
        assertFalse(name in ExtensionHost.operations.value)
        assertTrue(ExtensionHost.tryBeginOperation(name))
        ExtensionHost.endOperation(name)
    }

    @Test
    fun `parent id is stable per provider and url`() {
        val a = ExtensionHost.parentIdFor("Anime3rb", "https://example.com/bleach")
        val b = ExtensionHost.parentIdFor("Anime3rb", "https://example.com/bleach")
        val c = ExtensionHost.parentIdFor("Anime3rb", "https://example.com/naruto")
        val d = ExtensionHost.parentIdFor("Other", "https://example.com/bleach")
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertNotEquals(a, d)
        assertTrue(a.startsWith("ext_"))
    }

    @Test
    fun `media id carries the episode only for tv`() {
        assertEquals(
            "ext_abc-s1-e12",
            ExtensionHost.mediaIdFor("ext_abc", 1, 12, isTv = true)
        )
        assertEquals("ext_abc", ExtensionHost.mediaIdFor("ext_abc", 0, 0, isTv = false))
        assertEquals("ext_abc", ExtensionHost.mediaIdFor("ext_abc", 1, 12, isTv = false))
    }

    private fun stream(
        url: String = "https://cdn.example.com/video.mp4",
        quality: Int = 720,
        name: String = "Anime3rb",
        referer: String = "https://anime3rb.example/",
        headers: Map<String, String> = emptyMap(),
        isM3u8: Boolean = false,
        isDash: Boolean = false,
    ) = ExtensionStreamItem(
        source = "Anime3rb",
        name = name,
        url = url,
        referer = referer,
        quality = quality,
        headers = headers,
        type = "VIDEO",
        isM3u8 = isM3u8,
        isDash = isDash,
        extractorData = null,
    )

    @Test
    fun `stream becomes a video file with referer header`() {
        val file = ExtensionHost.streamToVideoFile(stream(), season = 1, episode = 3)
        assertEquals(720, file.resolution)
        assertEquals("mp4", file.streamType)
        assertEquals(1, file.season)
        assertEquals(3, file.episode)
        assertEquals("https://anime3rb.example/", file.headers?.get("Referer"))
    }

    @Test
    fun `hls and dash streams are marked for the player and download gate`() {
        val hls = ExtensionHost.streamToVideoFile(
            stream(url = "https://cdn.example.com/index.m3u8", isM3u8 = true), 0, 0
        )
        assertEquals("hls", hls.streamType)
        val dash = ExtensionHost.streamToVideoFile(
            stream(url = "https://cdn.example.com/manifest.mpd", isDash = true), 0, 0
        )
        assertEquals("dash", dash.streamType)
    }

    @Test
    fun `quality falls back to the stream name label`() {
        val file = ExtensionHost.streamToVideoFile(
            stream(quality = 0, name = "Server 1080p"), 0, 0
        )
        assertEquals(1080, file.resolution)
    }

    @Test
    fun `unknown sentinel quality reads the height from the link name`() {
        // Anime3rb never sets a numeric quality: all three links
        // arrive as Qualities.Unknown (400) named "Anime3rb 1080p"
        // and friends, as CloudStream's picker shows them. Reading
        // 400 as a height collapsed them into one "400p" row.
        val heights = listOf("Anime3rb 1080p", "Anime3rb 720p", "Anime3rb 480p")
            .map { name ->
                ExtensionHost.streamToVideoFile(
                    stream(quality = ExtensionHost.UNKNOWN_QUALITY, name = name), 1, 1
                ).resolution
            }
        assertEquals(listOf(1080, 720, 480), heights)
    }

    @Test
    fun `unknown sentinel without a named height stays unspecified`() {
        val file = ExtensionHost.streamToVideoFile(
            stream(quality = ExtensionHost.UNKNOWN_QUALITY, name = "Anime3rb"), 1, 1
        )
        assertEquals(0, file.resolution)
        assertEquals("Anime3rb", file.sizeString)
    }

    @Test
    fun `existing referer header is not overwritten`() {
        val file = ExtensionHost.streamToVideoFile(
            stream(headers = mapOf("referer" to "https://keep.example/")), 0, 0
        )
        assertEquals("https://keep.example/", file.headers?.get("referer"))
        assertNull(file.headers?.get("Referer"))
    }

    @Test
    fun `download source carries the extension label`() {
        assertEquals("ext:Anime3rb", ExtensionHost.downloadSourceFor("Anime3rb"))
        assertEquals("Anime3rb", ExtensionHost.downloadLabelFor("ext:Anime3rb"))
        assertNull(ExtensionHost.downloadLabelFor("animeify"))
        assertNull(ExtensionHost.downloadLabelFor(""))
    }

    @Test
    fun `errors read as plain arabic`() {
        val message = ExtensionHost.errorMessage(
            ExtensionException(ExtensionErrorKind.HashMismatch, "raw english")
        )
        assertTrue(message.contains("بصمة"))
        assertTrue(!message.contains("raw"))
    }
}
