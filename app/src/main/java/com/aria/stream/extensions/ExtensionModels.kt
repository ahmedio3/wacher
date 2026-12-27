package com.aria.stream.extensions

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Host-side models for CloudStream extensions. The UI phase talks only to
 * these and to [ExtensionManager]; it never touches the compat types an
 * extension was compiled against.
 */

enum class ExtensionErrorKind {
    InvalidInput,
    Network,
    InvalidRepository,
    HashMismatch,
    RequiresResources,
    InvalidPackage,
    LoadFailed,
    ProviderFailed,
    NotFound,
    Disabled,
}

class ExtensionException(
    val kind: ExtensionErrorKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

data class RepositoryInfo(
    @JsonProperty("iconUrl") val iconUrl: String? = null,
    @JsonProperty("name") val name: String = "",
    @JsonProperty("description") val description: String? = null,
    @JsonProperty("manifestVersion") val manifestVersion: Int = 1,
    @JsonProperty("pluginLists") val pluginLists: List<String> = emptyList(),
    /** The URL this repository was fetched from; not part of its JSON. */
    val sourceUrl: String = "",
)

data class SitePluginInfo(
    @JsonProperty("url") val url: String = "",
    @JsonProperty("status") val status: Int = 0,
    @JsonProperty("version") val version: Int = 0,
    @JsonProperty("apiVersion") val apiVersion: Int = 1,
    @JsonProperty("name") val name: String = "",
    @JsonProperty("internalName") val internalName: String = "",
    @JsonProperty("authors") val authors: List<String> = emptyList(),
    @JsonProperty("description") val description: String? = null,
    @JsonProperty("repositoryUrl") val repositoryUrl: String? = null,
    @JsonProperty("tvTypes") val tvTypes: List<String>? = null,
    @JsonProperty("language") val language: String? = null,
    @JsonProperty("iconUrl") val iconUrl: String? = null,
    @JsonProperty("fileSize") val fileSize: Long? = null,
    @JsonProperty("fileHash") val fileHash: String? = null,
)

data class SavedRepository(
    @JsonProperty("url") val url: String = "",
    @JsonProperty("name") val name: String = "",
)

data class InstalledExtension(
    @JsonProperty("internalName") val internalName: String = "",
    @JsonProperty("name") val name: String = "",
    @JsonProperty("version") val version: Int = 0,
    @JsonProperty("fileName") val fileName: String = "",
    @JsonProperty("fileHash") val fileHash: String? = null,
    @JsonProperty("repositoryUrl") val repositoryUrl: String? = null,
    @JsonProperty("pluginUrl") val pluginUrl: String? = null,
    @JsonProperty("enabled") val enabled: Boolean = true,
    @JsonProperty("installedAt") val installedAt: Long = 0L,
)

data class ExtensionState(
    @JsonProperty("repositories") val repositories: List<SavedRepository> = emptyList(),
    @JsonProperty("installed") val installed: List<InstalledExtension> = emptyList(),
)

data class UpdateInfo(
    val installed: InstalledExtension,
    val available: SitePluginInfo,
    val repositoryUrl: String,
)

/**
 * One update check: what was found, plus how much of the check
 * could not run — repositories that failed to answer and installed
 * extensions no answering repository lists. The UI must not claim
 * «all updated» while either count is above zero.
 */
data class UpdateCheckResult(
    val updates: List<UpdateInfo>,
    val failedRepositories: Int = 0,
    val uncheckedExtensions: Int = 0,
)

/** Opening an extension's own settings: opened, none exist, or it failed. */
enum class OpenSettingsResult { Opened, None, Failed }

data class MainPageSection(
    val name: String,
    val data: String,
    val horizontalImages: Boolean = false,
)

data class ExtensionProviderInfo(
    val extensionInternalName: String,
    val providerName: String,
    val mainUrl: String,
    val lang: String,
    val types: List<String>,
    val hasMainPage: Boolean,
    val hasQuickSearch: Boolean,
    val mainPage: List<MainPageSection>,
)

data class ExtensionSearchItem(
    val name: String,
    val url: String,
    val apiName: String,
    val posterUrl: String?,
    val posterHeaders: Map<String, String>?,
    val year: Int?,
    val type: String?,
    val quality: String?,
    val score: Double?,
    val dubStatus: List<String> = emptyList(),
    val episodeCounts: Map<String, Int> = emptyMap(),
)

data class ExtensionSearchResult(
    val items: List<ExtensionSearchItem>,
    val hasNext: Boolean,
)

data class ExtensionHomeSection(
    val name: String,
    val items: List<ExtensionSearchItem>,
    val horizontalImages: Boolean,
)

data class ExtensionHomeResult(
    val sections: List<ExtensionHomeSection>,
    val hasNext: Boolean,
)

data class ExtensionEpisodeItem(
    val data: String,
    val name: String?,
    val season: Int?,
    val episode: Int?,
    val posterUrl: String?,
    val description: String?,
    val date: Long?,
    val runTime: Int?,
    val score: Double?,
    /** Dubbed/Subbed group for anime responses, null otherwise. */
    val group: String? = null,
)

data class ExtensionDetailItem(
    val name: String,
    val url: String,
    val apiName: String,
    val type: String,
    val posterUrl: String?,
    val backgroundPosterUrl: String?,
    val logoUrl: String?,
    val year: Int?,
    val plot: String?,
    val score: Double?,
    val tags: List<String>?,
    val duration: Int?,
    val showStatus: String?,
    val episodes: List<ExtensionEpisodeItem>,
    val recommendations: List<ExtensionSearchItem>,
    val actors: List<ExtensionActorItem> = emptyList(),
    /** Trailer urls the extension declared, opened externally. */
    val trailers: List<String> = emptyList(),
    val comingSoon: Boolean,
    /** Playback data for movie/live responses, passed to loadLinks. */
    val dataUrl: String?,
    /** MAL id the extension declared in syncData, when it declared one. */
    val malId: Int? = null,
)

data class ExtensionActorItem(
    val name: String,
    val imageUrl: String?,
    val role: String?,
)

data class ExtensionStreamItem(
    val source: String,
    val name: String,
    val url: String,
    val referer: String,
    val quality: Int,
    val headers: Map<String, String>,
    val type: String,
    val isM3u8: Boolean,
    val isDash: Boolean,
    val extractorData: String?,
)

data class ExtensionSubtitleItem(
    val lang: String,
    val url: String,
    val headers: Map<String, String>?,
    /** Normalized language tag ("ar", "en", ...); null when unknown. */
    val langTag: String? = null,
)

data class ExtensionLinksResult(
    val streams: List<ExtensionStreamItem>,
    val subtitles: List<ExtensionSubtitleItem>,
)
