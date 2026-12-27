package com.aria.stream.extensions

import android.app.Activity
import dalvik.system.PathClassLoader
import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.mapper
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.extractorApis
import java.io.File
import java.util.zip.ZipFile

data class ExtensionManifest(
    val name: String?,
    val pluginClassName: String?,
    val requiresResources: Boolean,
    val version: Int?,
)

/**
 * An extension whose package was read and whose plugin class was created
 * off the main thread, waiting for [ExtensionLoader.activate]. The
 * provider/extractor snapshots are taken before the class loads, so a
 * registration made by a static initializer or the constructor is still
 * attributed to this extension and rolled back with it.
 */
class PreparedExtension(
    val plugin: Plugin,
    val classLoader: PathClassLoader,
    val providersBefore: Set<MainAPI>,
    val extractorsBefore: Set<ExtractorApi>,
)

class LoadedExtension(
    val installed: InstalledExtension,
    val plugin: Plugin,
    val providers: List<MainAPI>,
    val extractors: List<ExtractorApi>,
    val classLoader: PathClassLoader,
)

/**
 * Loads one .cs3 extension in its own class loader. Every failure is
 * contained: a broken extension rolls back whatever it registered and
 * reports an error instead of taking the app down.
 */
object ExtensionLoader {

    fun readManifest(file: File): Result<ExtensionManifest> = runCatching {
        ZipFile(file).use { zip ->
            val manifestEntry = zip.getEntry("manifest.json")
                ?: throw ExtensionException(
                    ExtensionErrorKind.InvalidPackage,
                    "Extension has no manifest.json"
                )
            if (zip.getEntry("classes.dex") == null) {
                throw ExtensionException(
                    ExtensionErrorKind.InvalidPackage,
                    "Extension has no classes.dex"
                )
            }
            val text = zip.getInputStream(manifestEntry).bufferedReader().readText()
            val manifest = mapper.readValue<BasePlugin.Manifest>(text)
            ExtensionManifest(
                name = manifest.name,
                pluginClassName = manifest.pluginClassName,
                requiresResources = manifest.requiresResources,
                version = manifest.version,
            )
        }
    }.mapError(ExtensionErrorKind.InvalidPackage)

    /**
     * The heavy half of loading — zip, manifest, dex class loading and
     * plugin construction — with no UI access, so the caller runs it off
     * the main thread. Startup used to do all of this for every enabled
     * extension in one unbroken block on the UI thread.
     */
    fun prepare(
        parentClassLoader: ClassLoader,
        installed: InstalledExtension,
        file: File,
    ): Result<PreparedExtension> {
        val manifest = readManifest(file).getOrElse { return Result.failure(it) }
        if (manifest.requiresResources) {
            return failure(
                ExtensionErrorKind.RequiresResources,
                "Extension ${installed.name} needs bundled resources, which this host does not support"
            )
        }
        val pluginClassName = manifest.pluginClassName?.takeIf { it.isNotBlank() }
            ?: return failure(
                ExtensionErrorKind.InvalidPackage,
                "Extension ${installed.name} does not name its plugin class"
            )
        if (!file.isFile) {
            return failure(
                ExtensionErrorKind.NotFound,
                "Extension file for ${installed.name} is missing"
            )
        }
        // Android refuses to load dex from a writable file on newer
        // versions; the file is only made writable again to replace it.
        runCatching { file.setReadOnly() }

        val providersBefore = synchronized(APIHolder.allProviders) {
            APIHolder.allProviders.toSet()
        }
        val extractorsBefore = synchronized(extractorApis) { extractorApis.toSet() }

        return runCatching {
            val classLoader = PathClassLoader(file.absolutePath, parentClassLoader)
            val pluginClass = classLoader.loadClass(pluginClassName)
            if (!Plugin::class.java.isAssignableFrom(pluginClass)) {
                throw ExtensionException(
                    ExtensionErrorKind.InvalidPackage,
                    "$pluginClassName is not a Plugin"
                )
            }
            val plugin = pluginClass.getDeclaredConstructor().newInstance() as Plugin
            plugin.filename = file.absolutePath
            PreparedExtension(plugin, classLoader, providersBefore, extractorsBefore)
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { error ->
                rollback(providersBefore, extractorsBefore)
                Result.failure(loadFailure(installed, error))
            }
        )
    }

    /**
     * The main-thread half: [activity] is required, extensions receive
     * it in Plugin.load and some cast it, so an application context is
     * not a substitute. Isolated so a throwing extension cannot crash
     * the host or leave half-registrations behind.
     */
    fun activate(
        activity: Activity,
        installed: InstalledExtension,
        prepared: PreparedExtension,
    ): Result<LoadedExtension> {
        // Extensions reach for the foreground activity and app context
        // through these holders, exactly as they do in CloudStream.
        com.lagradost.cloudstream3.CommonActivity.activity = activity
        com.lagradost.cloudstream3.CloudStreamApp.context = activity
        return runCatching {
            prepared.plugin.load(activity)

            val providers = synchronized(APIHolder.allProviders) {
                APIHolder.allProviders.filter { it !in prepared.providersBefore }
            }
            val extractors = synchronized(extractorApis) {
                extractorApis.filter { it !in prepared.extractorsBefore }
            }
            if (providers.isEmpty() && extractors.isEmpty()) {
                throw ExtensionException(
                    ExtensionErrorKind.LoadFailed,
                    "Extension ${installed.name} registered no providers"
                )
            }
            providers.forEach { provider -> runCatching { provider.init() } }
            LoadedExtension(
                installed, prepared.plugin, providers, extractors,
                prepared.classLoader,
            )
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { error ->
                rollback(prepared.providersBefore, prepared.extractorsBefore)
                Result.failure(loadFailure(installed, error))
            }
        )
    }

    private fun loadFailure(
        installed: InstalledExtension,
        error: Throwable,
    ): ExtensionException =
        if (error is ExtensionException) error
        else ExtensionException(
            ExtensionErrorKind.LoadFailed,
            "Extension ${installed.name} failed to load: " +
                (error.cause?.message ?: error.message ?: error.javaClass.simpleName),
            error,
        )

    fun unload(loaded: LoadedExtension) {
        runCatching { loaded.plugin.beforeUnload() }
        synchronized(APIHolder.allProviders) {
            APIHolder.allProviders.removeAll(loaded.providers.toSet())
        }
        loaded.providers.forEach { APIHolder.removePluginMapping(it) }
        synchronized(extractorApis) {
            extractorApis.removeAll(loaded.extractors.toSet())
        }
    }

    private fun rollback(
        providersBefore: Set<MainAPI>,
        extractorsBefore: Set<ExtractorApi>,
    ) {
        val addedProviders = synchronized(APIHolder.allProviders) {
            val added = APIHolder.allProviders.filter { it !in providersBefore }
            APIHolder.allProviders.removeAll(added.toSet())
            added
        }
        addedProviders.forEach { APIHolder.removePluginMapping(it) }
        synchronized(extractorApis) {
            val added = extractorApis.filter { it !in extractorsBefore }
            extractorApis.removeAll(added.toSet())
        }
    }
}
