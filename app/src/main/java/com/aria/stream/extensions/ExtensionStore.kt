package com.aria.stream.extensions

import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.mapper
import java.io.File
import java.security.MessageDigest

/**
 * Local record of saved repositories and installed extensions, one JSON
 * file beside the .cs3 files. No silent changes: every write here comes
 * from an explicit install, removal, enable/disable or repository edit.
 */
class ExtensionStore(private val baseDir: File) {
    val extensionsDir: File = File(baseDir, "extensions")
    private val stateFile: File = File(extensionsDir, "state.json")
    private val backupFile: File = File(extensionsDir, "state.json.bak")
    private val lock = Any()
    private var cached: ExtensionState? = null

    fun state(): ExtensionState = synchronized(lock) {
        cached ?: loadLocked().also { cached = it }
    }

    /**
     * A damaged state.json must never silently erase the installed
     * list: the damaged file is kept aside for inspection and the
     * last valid backup takes its place. Only when neither copy
     * can be read does the store start empty, with both damaged
     * files still preserved beside it.
     */
    private fun loadLocked(): ExtensionState {
        parseState(stateFile)?.let { return it }
        if (stateFile.isFile) quarantine(stateFile)
        parseState(backupFile)?.let { restored ->
            runCatching {
                extensionsDir.mkdirs()
                backupFile.copyTo(stateFile, overwrite = true)
            }
            return restored
        }
        if (backupFile.isFile) quarantine(backupFile)
        return ExtensionState()
    }

    private fun parseState(file: File): ExtensionState? {
        if (!file.isFile) return null
        return runCatching {
            mapper.readValue<ExtensionState>(file.readText())
        }.getOrNull()
    }

    /** Moves a damaged file aside instead of deleting the evidence. */
    private fun quarantine(file: File) {
        runCatching {
            var aside = File(
                extensionsDir,
                "${file.name}.corrupt-${System.currentTimeMillis()}"
            )
            var suffix = 1
            while (aside.exists()) {
                aside = File(
                    extensionsDir,
                    "${file.name}.corrupt-${System.currentTimeMillis()}-${suffix++}"
                )
            }
            if (!file.renameTo(aside)) {
                file.copyTo(aside, overwrite = false)
                file.delete()
            }
        }
    }

    private fun saveLocked(state: ExtensionState) {
        extensionsDir.mkdirs()
        val text = mapper.writeValueAsString(state)
        val tmp = File(extensionsDir, "state.json.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(text)
            tmp.delete()
        }
        // The backup is always the last state that was written
        // successfully, so a later corruption recovers this list.
        runCatching {
            val backupTmp = File(extensionsDir, "state.json.bak.tmp")
            backupTmp.writeText(text)
            if (!backupTmp.renameTo(backupFile)) {
                backupFile.writeText(text)
                backupTmp.delete()
            }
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
        /**
         * Safe on-disk name for a NEW extension install. Sanitising
         * alone collides: "a/b", "a b" and "a_b" would all become
         * a_b.cs3 and overwrite each other, so a short fingerprint
         * of the exact internal name rides along. Installs that
         * already exist keep the name recorded for them.
         */
        fun fileNameFor(internalName: String): String {
            val safe = internalName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('.', '_')
                .ifBlank { "extension" }
                .take(64)
                .trim('.', '_')
                .ifBlank { "extension" }
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest(internalName.toByteArray(Charsets.UTF_8))
                .take(4)
                .joinToString("") { "%02x".format(it) }
            return "$safe-$fingerprint.cs3"
        }
    }
}
