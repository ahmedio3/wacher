package com.aria.stream.extensions

import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.mapper
import java.io.File

/**
 * Local record of saved repositories and installed extensions, one JSON
 * file beside the .cs3 files. No silent changes: every write here comes
 * from an explicit install, removal, enable/disable or repository edit.
 */
class ExtensionStore(private val baseDir: File) {
    val extensionsDir: File = File(baseDir, "extensions")
    private val stateFile: File = File(extensionsDir, "state.json")
    private val lock = Any()
    private var cached: ExtensionState? = null

    fun state(): ExtensionState = synchronized(lock) {
        cached ?: loadLocked().also { cached = it }
    }

    private fun loadLocked(): ExtensionState {
        if (!stateFile.isFile) return ExtensionState()
        return runCatching {
            mapper.readValue<ExtensionState>(stateFile.readText())
        }.getOrDefault(ExtensionState())
    }

    private fun saveLocked(state: ExtensionState) {
        extensionsDir.mkdirs()
        val tmp = File(extensionsDir, "state.json.tmp")
        tmp.writeText(mapper.writeValueAsString(state))
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(mapper.writeValueAsString(state))
            tmp.delete()
        }
        cached = state
    }

    fun repositories(): List<SavedRepository> = state().repositories

    fun addRepository(repository: SavedRepository) {
        synchronized(lock) {
            val current = state()
            val next = current.repositories.filter { it.url != repository.url } + repository
            saveLocked(current.copy(repositories = next))
        }
    }

    fun removeRepository(url: String) {
        synchronized(lock) {
            val current = state()
            saveLocked(current.copy(repositories = current.repositories.filter { it.url != url }))
        }
    }

    fun installed(): List<InstalledExtension> = state().installed

    fun installed(internalName: String): InstalledExtension? =
        state().installed.firstOrNull { it.internalName == internalName }

    fun upsertInstalled(extension: InstalledExtension) {
        synchronized(lock) {
            val current = state()
            val next = current.installed
                .filter { it.internalName != extension.internalName } + extension
            saveLocked(current.copy(installed = next))
        }
    }

    fun removeInstalled(internalName: String) {
        synchronized(lock) {
            val current = state()
            saveLocked(
                current.copy(
                    installed = current.installed.filter { it.internalName != internalName }
                )
            )
        }
    }

    fun setEnabled(internalName: String, enabled: Boolean): InstalledExtension? {
        synchronized(lock) {
            val current = state()
            val existing = current.installed.firstOrNull { it.internalName == internalName }
                ?: return null
            val updated = existing.copy(enabled = enabled)
            saveLocked(
                current.copy(
                    installed = current.installed.map {
                        if (it.internalName == internalName) updated else it
                    }
                )
            )
            return updated
        }
    }

    fun extensionFile(extension: InstalledExtension): File =
        File(extensionsDir, extension.fileName)

    companion object {
        /** Safe on-disk name for an extension internal name. */
        fun fileNameFor(internalName: String): String {
            val safe = internalName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('.', '_')
                .ifBlank { "extension" }
            return "$safe.cs3"
        }
    }
}
