package com.aria.stream.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Manifest reading and the local installed-extensions record. */
class ExtensionStoreLoaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun cs3File(manifest: String, withDex: Boolean = true): File {
        val file = File(tmp.root, "test-${System.nanoTime()}.cs3")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            if (withDex) {
                zip.putNextEntry(ZipEntry("classes.dex"))
                zip.write(byteArrayOf(0x64, 0x65, 0x78))
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun manifestParses() {
        val file = cs3File(
            """{"name":"Anim3rb","pluginClassName":"com.example.Plugin","requiresResources":false,"version":2}"""
        )
        val manifest = ExtensionLoader.readManifest(file).getOrThrow()
        assertEquals("Anim3rb", manifest.name)
        assertEquals("com.example.Plugin", manifest.pluginClassName)
        assertFalse(manifest.requiresResources)
        assertEquals(2, manifest.version)
    }

    @Test
    fun manifestFlagsResourceExtensions() {
        val file = cs3File(
            """{"name":"Res","pluginClassName":"com.example.Plugin","requiresResources":true}"""
        )
        assertTrue(ExtensionLoader.readManifest(file).getOrThrow().requiresResources)
    }

    @Test
    fun packageWithoutDexOrManifestIsRejected() {
        val noDex = cs3File("""{"pluginClassName":"com.example.Plugin"}""", withDex = false)
        assertTrue(ExtensionLoader.readManifest(noDex).isFailure)

        val notZip = File(tmp.root, "broken.cs3").apply { writeText("not a zip") }
        assertTrue(ExtensionLoader.readManifest(notZip).isFailure)
    }

    @Test
    fun storeRoundTripsRepositoriesAndInstalled() {
        val store = ExtensionStore(tmp.root)
        store.addRepository(SavedRepository("https://example.com/repo", "Example"))
        store.upsertInstalled(
            InstalledExtension(
                internalName = "Anim3rb",
                name = "Anime3rb",
                version = 2,
                fileName = "Anim3rb.cs3",
                fileHash = "sha256-abc",
                repositoryUrl = "https://example.com/repo",
                pluginUrl = "https://example.com/Anim3rb.cs3",
                enabled = true,
                installedAt = 123L,
            )
        )

        val reopened = ExtensionStore(tmp.root)
        assertEquals(1, reopened.repositories().size)
        assertEquals("Example", reopened.repositories()[0].name)
        val installed = reopened.installed("Anim3rb")!!
        assertEquals(2, installed.version)
        assertTrue(installed.enabled)

        reopened.setEnabled("Anim3rb", false)
        assertFalse(ExtensionStore(tmp.root).installed("Anim3rb")!!.enabled)

        reopened.removeInstalled("Anim3rb")
        reopened.removeRepository("https://example.com/repo")
        val empty = ExtensionStore(tmp.root)
        assertTrue(empty.installed().isEmpty())
        assertTrue(empty.repositories().isEmpty())
    }

    @Test
    fun fileNameForSanitizesAndFingerprintsInternalName() {
        val plain = ExtensionStore.fileNameFor("Anim3rb")
        assertTrue(plain.startsWith("Anim3rb-"))
        assertTrue(plain.endsWith(".cs3"))
        // Names that sanitise to the same text must not collide on
        // disk and overwrite each other's file.
        val names = listOf("a/b c", "a_b_c", "a b/c", "A/B C")
            .map { ExtensionStore.fileNameFor(it) }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.all { it.endsWith(".cs3") && "/" !in it && " " !in it })
        assertTrue(
            ExtensionStore.fileNameFor("///").startsWith("extension-")
        )
        // Stable: the same internal name always names the same file.
        assertEquals(plain, ExtensionStore.fileNameFor("Anim3rb"))
    }

    @Test
    fun corruptStateRecoversFromBackupAndKeepsTheDamagedFile() {
        val store = ExtensionStore(tmp.root)
        store.addRepository(SavedRepository("https://example.com/repo", "Example"))
        store.upsertInstalled(
            InstalledExtension(
                internalName = "Anim3rb",
                name = "Anime3rb",
                version = 2,
                fileName = "Anim3rb.cs3",
                enabled = true,
            )
        )
        val dir = File(tmp.root, "extensions")
        File(dir, "state.json").writeText("{ not json !!")

        val reopened = ExtensionStore(tmp.root)
        assertEquals(1, reopened.installed().size)
        assertEquals("Anim3rb", reopened.installed()[0].internalName)
        assertEquals(1, reopened.repositories().size)
        // The damaged copy is preserved aside, not silently erased,
        // and state.json itself is valid again.
        val aside = dir.listFiles().orEmpty()
            .filter { it.name.startsWith("state.json.corrupt-") }
        assertEquals(1, aside.size)
        assertEquals("{ not json !!", aside[0].readText())
        assertEquals(
            1,
            ExtensionStore(tmp.root).installed().size
        )
    }

    @Test
    fun corruptStateWithoutBackupIsKeptAsideNotErased() {
        val dir = File(tmp.root, "extensions").apply { mkdirs() }
        File(dir, "state.json").writeText("broken")
        val store = ExtensionStore(tmp.root)
        assertTrue(store.installed().isEmpty())
        val aside = dir.listFiles().orEmpty()
            .filter { it.name.startsWith("state.json.corrupt-") }
        assertEquals(1, aside.size)
        assertEquals("broken", aside[0].readText())
    }
}
