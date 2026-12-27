package com.aria.stream.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Repository input shapes and index parsing, with the real arb shapes. */
class RepositoryClientTest {

    @Test
    fun shortCodeDirectAndSchemeInputsParse() {
        assertEquals(
            RepoInput.ShortCode("arb", "cutt.ly"),
            RepositoryClient.parseRepoInput("arb")
        )
        assertEquals(
            RepoInput.ShortCode("abc", "py.md"),
            RepositoryClient.parseRepoInput("!abc")
        )
        assertEquals(
            RepoInput.Direct("https://example.com/repo"),
            RepositoryClient.parseRepoInput(" https://example.com/repo ")
        )
        assertEquals(
            RepoInput.Direct("https://example.com/repo"),
            RepositoryClient.parseRepoInput("cloudstreamrepo://example.com/repo")
        )
        assertEquals(
            RepoInput.Direct("https://raw.githubusercontent.com/a/b/main/repo"),
            RepositoryClient.parseRepoInput(
                "cloudstreamrepo://https://raw.githubusercontent.com/a/b/main/repo"
            )
        )
        assertNull(RepositoryClient.parseRepoInput(""))
        assertNull(RepositoryClient.parseRepoInput("not a repo!"))
    }

    @Test
    fun repositoryAndPluginIndexParse() {
        val repo = RepositoryClient.parseRepositoryJson(
            """
            {
              "iconUrl": null,
              "name": "3rabi",
              "description": "Arabic extensions",
              "manifestVersion": 1,
              "pluginLists": ["https://example.com/plugins.json"]
            }
            """.trimIndent(),
            "https://example.com/repo"
        )!!
        assertEquals("3rabi", repo.name)
        assertEquals(listOf("https://example.com/plugins.json"), repo.pluginLists)
        assertEquals("https://example.com/repo", repo.sourceUrl)

        val plugins = RepositoryClient.parsePluginsJson(
            """
            [
              {
                "url": "https://example.com/Anim3rb.cs3",
                "status": 1,
                "version": 2,
                "apiVersion": 1,
                "name": "Anime3rb",
                "internalName": "Anim3rb",
                "authors": ["someone"],
                "description": null,
                "repositoryUrl": null,
                "tvTypes": ["TvSeries", "Anime"],
                "language": "ar",
                "iconUrl": null,
                "fileSize": 29742,
                "fileHash": "sha256-60549f8a"
              },
              { "url": "", "internalName": "" }
            ]
            """.trimIndent()
        )!!
        assertEquals(1, plugins.size)
        assertEquals("Anim3rb", plugins[0].internalName)
        assertEquals(2, plugins[0].version)
        assertEquals(29742L, plugins[0].fileSize)
        assertEquals("ar", plugins[0].language)
    }

    @Test
    fun duplicatePluginsKeepTheHighestVersionOnce() {
        fun plugin(name: String, version: Int) = SitePluginInfo(
            url = "https://example.com/$name-$version.cs3",
            version = version,
            name = name,
            internalName = name,
        )
        val deduped = RepositoryClient.dedupePlugins(
            listOf(
                plugin("Anim3rb", 2),
                plugin("Other", 1),
                plugin("Anim3rb", 5),
                plugin("Anim3rb", 3),
                plugin("Other", 1),
            )
        )
        assertEquals(listOf("Anim3rb", "Other"), deduped.map { it.internalName })
        assertEquals(5, deduped[0].version)
        assertEquals(1, deduped[1].version)
    }

    @Test
    fun invalidIndexJsonIsRejected() {
        assertNull(RepositoryClient.parseRepositoryJson("{}", "https://example.com/repo"))
        assertNull(RepositoryClient.parseRepositoryJson("not json", "https://example.com/repo"))
        assertNull(RepositoryClient.parsePluginsJson("not json"))
    }

    @Test
    fun boundedReadStopsPastTheCeiling() {
        val small = "index".toByteArray()
        assertTrue(
            RepositoryClient.readBounded(small.inputStream(), 16)
                ?.contentEquals(small) == true
        )
        // Exactly at the ceiling is fine; one byte past it is not,
        // and the reader gives up instead of buffering everything.
        assertTrue(
            RepositoryClient.readBounded(ByteArray(16).inputStream(), 16) != null
        )
        assertNull(
            RepositoryClient.readBounded(ByteArray(17).inputStream(), 16)
        )
        assertNull(
            RepositoryClient.readBounded(ByteArray(1_000_000).inputStream(), 16)
        )
    }

    @Test
    fun hashVerificationAcceptsPrefixedAndBareHex() {
        val bytes = "extension-bytes".toByteArray()
        val hex = RepositoryClient.sha256Hex(bytes)
        assertTrue(RepositoryClient.verifyHash("sha256-$hex", bytes))
        assertTrue(RepositoryClient.verifyHash(hex.uppercase(), bytes))
        assertFalse(RepositoryClient.verifyHash("sha256-0000", bytes))
        assertFalse(RepositoryClient.verifyHash(null, bytes))
        assertFalse(RepositoryClient.verifyHash("", bytes))
    }
}
