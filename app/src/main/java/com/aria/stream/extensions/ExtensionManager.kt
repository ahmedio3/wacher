package com.aria.stream.extensions

import android.app.Activity
import android.content.Context
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Collections

/**
 * The one entry point the UI phase uses for extensions: repositories,
 * install/update/remove, enable/disable, and per-provider search, home,
 * detail and link calls. Every extension call is isolated; one broken
 * extension returns a failure instead of crashing or switching sources.
 * Nothing here updates silently: [checkForUpdates] only reports, and
 * [install] runs when the user asks.
 */
class ExtensionManager(context: Context) {
    private val store = ExtensionStore(context.filesDir)
    private val repositoryClient = RepositoryClient()
    private val mutex = Mutex()
    private val loaded = mutableMapOf<String, LoadedExtension>()

    // ---------------------------------------------------------- repositories

    fun repositories(): List<SavedRepository> = store.repositories()

    suspend fun addRepository(input: String): Result<RepositoryInfo> {
        val url = repositoryClient.resolveRepoUrl(input)
            .getOrElse { return Result.failure(it) }
        val repository = repositoryClient.fetchRepository(url)
            .getOrElse { return Result.failure(it) }
        withContext(Dispatchers.IO) {
            store.addRepository(SavedRepository(url = url, name = repository.name))
        }
        return Result.success(repository)
    }

    suspend fun removeRepository(url: String) =
        withContext(Dispatchers.IO) { store.removeRepository(url) }

    suspend fun fetchRepositoryPlugins(
        repositoryUrl: String,
    ): Result<Pair<RepositoryInfo, List<SitePluginInfo>>> {
        val repository = repositoryClient.fetchRepository(repositoryUrl)
            .getOrElse { return Result.failure(it) }
        val plugins = repositoryClient.fetchPlugins(repository)
            .getOrElse { return Result.failure(it) }
        return Result.success(repository to plugins)
    }

    suspend fun fetchAllRepositoryPlugins(
    ): Result<List<Pair<RepositoryInfo, List<SitePluginInfo>>>> {
        val results = mutableListOf<Pair<RepositoryInfo, List<SitePluginInfo>>>()
        for (saved in store.repositories()) {
            fetchRepositoryPlugins(saved.url)
                .onSuccess { results.add(it) }
                .onFailure { return Result.failure(it) }
        }
        return Result.success(results)
    }

    // ------------------------------------------------------------- installed

    fun installed(): List<InstalledExtension> = store.installed()

    fun installed(internalName: String): InstalledExtension? = store.installed(internalName)

    fun isLoaded(internalName: String): Boolean = synchronized(loaded) {
        loaded.containsKey(internalName)
    }

    /**
     * Runs the extension's own settings entry point, if it has one.
     * «No settings» and «settings crashed» are different answers and
     * the UI words them differently.
     */
    fun openSettings(internalName: String, activity: Activity): OpenSettingsResult {
        val extension = synchronized(loaded) { loaded[internalName] }
            ?: return OpenSettingsResult.None
        val opener = extension.plugin.openSettings
            ?: return OpenSettingsResult.None
        return if (runCatching { opener(activity) }.isSuccess) {
            OpenSettingsResult.Opened
        } else {
            OpenSettingsResult.Failed
        }
    }

    /**
     * Downloads, hash-checks and loads one extension. Used for both a
     * first install and a manual update the user confirmed.
     */
    suspend fun install(
        plugin: SitePluginInfo,
        repositoryUrl: String?,
        activity: Activity,
    ): Result<InstalledExtension> = mutex.withLock {
        val bytes = repositoryClient.downloadBytes(plugin.url)
            .getOrElse { return@withLock Result.failure(it) }
        // Hashing up to 50 MB must not run on the caller's thread,
        // which is Main when the settings page asks.
        val (hashMatches, computedHash) = withContext(Dispatchers.Default) {
            val matches = plugin.fileHash.isNullOrBlank() ||
                RepositoryClient.verifyHash(plugin.fileHash, bytes)
            matches to "sha256-" + RepositoryClient.sha256Hex(bytes)
        }
        if (!hashMatches) {
            return@withLock failure(
                ExtensionErrorKind.HashMismatch,
                "Downloaded ${plugin.name} does not match the index hash; not installed"
            )
        }
        val previousRecord = withContext(Dispatchers.IO) {
            store.installed(plugin.internalName)
        }
        // Commit window: from here the file on disk, the stored
        // record and the loaded provider must move together, so a
        // cancellation (leaving the page, rotation) must not strand
        // a half-swapped install or skip the rollback.
        return@withLock withContext(NonCancellable) {
            val prepared = withContext(Dispatchers.IO) {
                store.extensionsDir.mkdirs()
                val tmp = File(store.extensionsDir, "download-${System.nanoTime()}.cs3")
                try {
                    tmp.writeBytes(bytes)
                    val manifest = ExtensionLoader.readManifest(tmp)
                        .getOrElse { return@withContext Result.failure(it) }
                    if (manifest.requiresResources) {
                        return@withContext failure(
                            ExtensionErrorKind.RequiresResources,
                            "Extension ${plugin.name} needs bundled resources, which this host does not support"
                        )
                    }
                    // An update keeps the file name it was installed
                    // under; only a new install gets the fingerprinted
                    // name, so nothing already on disk is orphaned.
                    val fileName = store.installed(plugin.internalName)
                        ?.fileName?.takeIf { it.isNotBlank() }
                        ?: ExtensionStore.fileNameFor(plugin.internalName)
                    val target = File(store.extensionsDir, fileName)
                    // Keep the working version until the new one has
                    // loaded: a failed update must not destroy it. The
                    // old file moves aside and only goes away after a
                    // successful load (see the fold below).
                    val backup = File(store.extensionsDir, "$fileName.bak")
                    if (backup.exists()) {
                        backup.setWritable(true)
                        backup.delete()
                    }
                    synchronized(loaded) { loaded.remove(plugin.internalName) }
                        ?.let { ExtensionLoader.unload(it) }
                    if (target.exists()) {
                        target.setWritable(true)
                        if (!target.renameTo(backup)) {
                            target.copyTo(backup, overwrite = true)
                            target.delete()
                        }
                        backup.setReadOnly()
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    target.setReadOnly()
                    val record = InstalledExtension(
                        internalName = plugin.internalName,
                        name = plugin.name,
                        version = plugin.version,
                        fileName = fileName,
                        fileHash = plugin.fileHash ?: computedHash,
                        repositoryUrl = repositoryUrl,
                        pluginUrl = plugin.url,
                        enabled = true,
                        installedAt = System.currentTimeMillis(),
                    )
                    store.upsertInstalled(record)
                    Result.success(record)
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            }
            val record = prepared.getOrElse { return@withContext Result.failure(it) }
            val previous = previousRecord
            // Plugin.load receives the Activity and may touch UI, so it runs
            // on the main thread even though the download did not.
            loadLocked(activity, record).fold(
                onSuccess = {
                    // The new version works; the backup can go.
                    withContext(Dispatchers.IO) {
                        val backup = File(store.extensionsDir, "${record.fileName}.bak")
                        if (backup.exists()) {
                            backup.setWritable(true)
                            backup.delete()
                        }
                    }
                    Result.success(record)
                },
                onFailure = { error ->
                    if (previous != null) {
                        // Roll the working version back: restore its file
                        // and record, and load it again, so a broken
                        // update leaves the extension as it was.
                        withContext(Dispatchers.IO) {
                            val target = store.extensionFile(record)
                            val backup = File(store.extensionsDir, "${record.fileName}.bak")
                            if (backup.exists()) {
                                if (target.exists()) {
                                    target.setWritable(true)
                                    target.delete()
                                }
                                if (!backup.renameTo(target)) {
                                    backup.copyTo(target, overwrite = true)
                                    backup.delete()
                                }
                                target.setReadOnly()
                            }
                        }
                        withContext(Dispatchers.IO) {
                            store.upsertInstalled(previous)
                        }
                        loadLocked(activity, previous)
                    } else {
                        // First install: keep the file and record, disabled,
                        // so the UI can show why it failed instead of it
                        // vanishing.
                        withContext(Dispatchers.IO) {
                            store.setEnabled(record.internalName, false)
                        }
                    }
                    Result.failure(error)
                }
            )
        }
    }

    /**
     * Reports available updates; installs nothing. Each repository
     * answers on its own: one dead repository neither blocks the
     * others nor lets the result claim everything was checked.
     * Repositories an installed extension came from are checked
     * even after they leave the saved list, and the highest
     * version any repository offers is the one reported.
     */
    suspend fun checkForUpdates(): Result<UpdateCheckResult> {
        val installed = store.installed()
        if (installed.isEmpty()) {
            return Result.success(UpdateCheckResult(emptyList()))
        }
        val urls = (
            store.repositories().map { it.url } +
                installed.mapNotNull { it.repositoryUrl }
            ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val repositories =
            mutableListOf<Pair<RepositoryInfo, List<SitePluginInfo>>>()
        var failedRepositories = 0
        for (url in urls) {
            fetchRepositoryPlugins(url)
                .onSuccess { repositories.add(it) }
                .onFailure { failedRepositories++ }
        }
        val updates = mutableListOf<UpdateInfo>()
        var uncheckedExtensions = 0
        for (record in installed) {
            val candidates = repositories.flatMap { (repository, plugins) ->
                plugins
                    .filter { it.internalName == record.internalName }
                    .map { repository to it }
            }
            if (candidates.isEmpty()) {
                // No answering repository lists it, so its update
                // state is unknown, not «up to date».
                uncheckedExtensions++
                continue
            }
            fun changedHash(available: SitePluginInfo): Boolean =
                !available.fileHash.isNullOrBlank() &&
                    !record.fileHash.isNullOrBlank() &&
                    available.fileHash.lowercase() !=
                    record.fileHash.lowercase()
            val (repository, available) = candidates.maxWithOrNull(
                compareBy<Pair<RepositoryInfo, SitePluginInfo>> {
                    it.second.version
                }.thenBy { changedHash(it.second) }
            ) ?: continue
            if (available.version > record.version ||
                (available.version == record.version && changedHash(available))
            ) {
                updates.add(UpdateInfo(record, available, repository.sourceUrl))
            }
        }
        return Result.success(
            UpdateCheckResult(
                updates = updates,
                failedRepositories = failedRepositories,
                uncheckedExtensions = uncheckedExtensions,
            )
        )
    }

    suspend fun uninstall(internalName: String): Result<Unit> = mutex.withLock {
        val record = withContext(Dispatchers.IO) { store.installed(internalName) }
            ?: return@withLock failure(
                ExtensionErrorKind.NotFound, "Extension $internalName is not installed"
            )
        // Provider, file and record go together or not at all.
        withContext(NonCancellable) {
            synchronized(loaded) { loaded.remove(internalName) }
                ?.let { ExtensionLoader.unload(it) }
            withContext(Dispatchers.IO) {
                val file = store.extensionFile(record)
                if (file.exists()) {
                    file.setWritable(true)
                    file.delete()
                }
                store.removeInstalled(internalName)
            }
        }
        Result.success(Unit)
    }

    suspend fun setEnabled(
        internalName: String,
        enabled: Boolean,
        activity: Activity,
    ): Result<InstalledExtension> = mutex.withLock {
        // The persisted switch and the loaded provider must agree,
        // so the write, the load/unload and any revert are one
        // commit window a cancellation cannot split.
        withContext(NonCancellable) {
            val record = withContext(Dispatchers.IO) {
                store.setEnabled(internalName, enabled)
            } ?: return@withContext failure(
                ExtensionErrorKind.NotFound, "Extension $internalName is not installed"
            )
            if (enabled) {
                // The persisted switch must tell the truth: an extension
                // that failed to load is not enabled, whatever was
                // written before the attempt.
                loadLocked(activity, record).fold(
                    onSuccess = { Result.success(record) },
                    onFailure = { error ->
                        withContext(Dispatchers.IO) {
                            store.setEnabled(internalName, false)
                        }
                        Result.failure(error)
                    }
                )
            } else {
                synchronized(loaded) { loaded.remove(internalName) }
                    ?.let { ExtensionLoader.unload(it) }
                Result.success(record)
            }
        }
    }

    /**
     * Loads every enabled extension; each failure stays its own.
     * [onEachLoaded] fires after each one so the UI can publish the
     * providers that are ready instead of waiting for the slowest.
     */
    suspend fun loadAllEnabled(
        activity: Activity,
        onEachLoaded: () -> Unit = {},
    ): List<Pair<InstalledExtension, Result<Unit>>> = mutex.withLock {
        store.installed().filter { it.enabled }.map { record ->
            val result = loadLocked(activity, record).map { }
            onEachLoaded()
            record to result
        }
    }

    /**
     * Caller holds [mutex], so loads stay sequential and the rollback
     * snapshots cannot interleave. The package/dex work runs on IO;
     * only Plugin.load (which may touch UI) runs on the main thread.
     */
    private suspend fun loadLocked(
        activity: Activity,
        record: InstalledExtension,
    ): Result<LoadedExtension> {
        synchronized(loaded) { loaded[record.internalName] }?.let {
            return Result.success(it)
        }
        val prepared = withContext(Dispatchers.IO) {
            ExtensionLoader.prepare(
                activity.classLoader, record, store.extensionFile(record),
            )
        }.getOrElse { return Result.failure(it) }
        val result = withContext(Dispatchers.Main) {
            ExtensionLoader.activate(activity, record, prepared)
        }
        result.onSuccess { extension ->
            synchronized(loaded) { loaded[record.internalName] = extension }
        }
        return result
    }

    // -------------------------------------------------------------- providers

    fun providers(): List<ExtensionProviderInfo> = synchronized(loaded) {
        loaded.values.flatMap { extension ->
            extension.providers.map { it.toProviderInfo(extension.installed.internalName) }
        }
    }

    private fun provider(providerName: String): MainAPI? = synchronized(loaded) {
        loaded.values.firstNotNullOfOrNull { extension ->
            extension.providers.firstOrNull { it.name == providerName }
        }
    }

    private suspend fun <T> providerCall(
        providerName: String,
        block: suspend (MainAPI) -> T,
    ): Result<T> {
        val provider = provider(providerName)
            ?: return failure(
                ExtensionErrorKind.NotFound,
                "Provider $providerName is not loaded"
            )
        return try {
            // Extension CPU (HTML/JSON parsing) must not run on Main:
            // callers are viewModelScope/LaunchedEffect, so without this
            // every provider call janks the UI on a low-end phone.
            Result.success(withContext(Dispatchers.IO) { block(provider) })
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(
                ExtensionException(
                    ExtensionErrorKind.ProviderFailed,
                    "$providerName failed: ${t.message ?: t.javaClass.simpleName}",
                    t,
                )
            )
        }
    }

    suspend fun search(
        providerName: String,
        query: String,
        page: Int = 1,
    ): Result<ExtensionSearchResult> = providerCall(providerName) { provider ->
        if (query.isEmpty()) {
            return@providerCall ExtensionSearchResult(emptyList(), false)
        }
        val timeout = providerTimeout(provider.searchTimeoutMs, MAX_SEARCH_TIMEOUT_MS)
        // CloudStream semantics: a null return means "no results", not a
        // failure. Keep timeout and null apart so a healthy provider with
        // an empty answer is not shown to the user as broken.
        var completed = false
        var found: com.lagradost.cloudstream3.SearchResponseList? = null
        withTimeoutOrNull(timeout) {
            found = try {
                provider.search(query, page)
            } catch (_: NotImplementedError) {
                provider.search(query)?.let {
                    com.lagradost.cloudstream3.SearchResponseList(it, false)
                }
            }
            completed = true
        }
        if (!completed) throw ExtensionException(
            ExtensionErrorKind.ProviderFailed,
            "$providerName search timed out after ${timeout}ms"
        )
        ExtensionSearchResult(
            items = found?.items?.map { it.toSearchItem() } ?: emptyList(),
            hasNext = found?.hasNext ?: false,
        )
    }

    suspend fun quickSearch(
        providerName: String,
        query: String,
    ): Result<List<ExtensionSearchItem>> = providerCall(providerName) { provider ->
        val timeout = providerTimeout(provider.quickSearchTimeoutMs, MAX_SEARCH_TIMEOUT_MS)
        // Same null-means-empty rule as search; only a real timeout fails.
        var completed = false
        var result: List<com.lagradost.cloudstream3.SearchResponse>? = null
        withTimeoutOrNull(timeout) {
            result = provider.quickSearch(query)
            completed = true
        }
        if (!completed) throw ExtensionException(
            ExtensionErrorKind.ProviderFailed,
            "$providerName quick search timed out after ${timeout}ms"
        )
        result?.map { it.toSearchItem() } ?: emptyList()
    }

    suspend fun getMainPage(
        providerName: String,
        section: MainPageSection,
        page: Int = 1,
    ): Result<ExtensionHomeResult> = providerCall(providerName) { provider ->
        val timeout = providerTimeout(provider.getMainPageTimeoutMs, MAX_SEARCH_TIMEOUT_MS)
        val response = withTimeoutOrNull(timeout) {
            provider.getMainPage(
                page,
                MainPageRequest(section.name, section.data, section.horizontalImages)
            )
        } ?: throw ExtensionException(
            ExtensionErrorKind.ProviderFailed,
            "$providerName main page timed out after ${timeout}ms"
        )
        ExtensionHomeResult(
            sections = response?.items?.map { list ->
                ExtensionHomeSection(
                    name = list.name,
                    items = list.list.map { it.toSearchItem() },
                    horizontalImages = list.isHorizontalImages,
                )
            } ?: emptyList(),
            hasNext = response?.hasNext ?: false,
        )
    }

    suspend fun loadDetail(
        providerName: String,
        url: String,
    ): Result<ExtensionDetailItem> = providerCall(providerName) { provider ->
        if (url.isBlank() || url == "[]" || url == "about:blank") {
            throw ExtensionException(
                ExtensionErrorKind.ProviderFailed,
                "$providerName load called with an empty url"
            )
        }
        val timeout = providerTimeout(provider.loadTimeoutMs)
        var timedOut = true
        val detail = withTimeoutOrNull(timeout) {
            provider.load(provider.fixUrl(url)).also { timedOut = false }
        }
        if (timedOut) {
            throw ExtensionException(
                ExtensionErrorKind.ProviderFailed,
                "$providerName load timed out after ${timeout}ms"
            )
        }
        val loaded = detail ?: throw ExtensionException(
            ExtensionErrorKind.ProviderFailed,
            "$providerName returned no details for $url"
        )
        loaded.toDetailItem()
    }

    suspend fun loadLinks(
        providerName: String,
        data: String,
        isCasting: Boolean = false,
    ): Result<ExtensionLinksResult> = providerCall(providerName) { provider ->
        val streams = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subtitles = Collections.synchronizedList(mutableListOf<SubtitleFile>())
        if (data.isBlank() || data == "[]" || data == "about:blank") {
            return@providerCall ExtensionLinksResult(emptyList(), emptyList())
        }
        val timeout = providerTimeout(provider.loadLinksTimeoutMs)
        var failure: Throwable? = null
        val finished = withTimeoutOrNull(timeout) {
            try {
                provider.loadLinks(
                    data,
                    isCasting,
                    { subtitle ->
                        // Same URL in another language is a different
                        // subtitle, not a duplicate.
                        if (subtitle.url.isNotBlank() &&
                            subtitles.none {
                                it.url == subtitle.url && it.lang == subtitle.lang
                            }
                        ) {
                            subtitles.add(subtitle)
                        }
                    },
                    { link ->
                        // Same URL at another quality, or with other
                        // headers/referer, is a different link.
                        if (link.url.isNotBlank() &&
                            streams.none {
                                it.url == link.url &&
                                    it.quality == link.quality &&
                                    it.name == link.name &&
                                    it.referer == link.referer &&
                                    it.headers == link.headers
                            }
                        ) {
                            streams.add(link)
                        }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Links already delivered survive a later failure,
                // exactly as in CloudStream.
                failure = e
                false
            }
        }
        if (failure != null && streams.isEmpty()) throw failure!!
        if (finished == null && streams.isEmpty()) {
            throw ExtensionException(
                ExtensionErrorKind.ProviderFailed,
                "$providerName timed out while finding links"
            )
        }
        ExtensionLinksResult(
            streams = synchronized(streams) { streams.map { it.toStreamItem() } },
            subtitles = synchronized(subtitles) { subtitles.map { it.toSubtitleItem() } },
        )
    }

    /**
     * CloudStream: 120s default, provider hint clamped to 5-480s.
     * Search, quick search and main pages pass a tighter ceiling:
     * nobody waits two minutes for a search answer, so those calls
     * give up after 30s whatever the provider asks for. Detail and
     * link loading keep the long ceiling; they do real work.
     */
    private fun providerTimeout(hint: Long?, maxMs: Long = 480_000L): Long =
        (hint ?: DEFAULT_PROVIDER_TIMEOUT_MS).coerceIn(5_000L, maxMs)

    companion object {
        const val DEFAULT_PROVIDER_TIMEOUT_MS: Long = 120_000L
        const val MAX_SEARCH_TIMEOUT_MS: Long = 30_000L
    }
}
