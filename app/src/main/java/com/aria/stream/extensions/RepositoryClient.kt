package com.aria.stream.extensions

import com.aria.stream.data.remote.HttpClients
import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.mapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/** What the user typed when adding a repository. */
sealed interface RepoInput {
    data class Direct(val url: String) : RepoInput
    data class ShortCode(val code: String, val service: String) : RepoInput
}

/**
 * Fetches extension repositories: a short code (arb), a direct URL, or a
 * cloudstreamrepo:// link all resolve to a repository JSON whose
 * pluginLists point at plugins.json indexes.
 */
class RepositoryClient(
    private val client: OkHttpClient = HttpClients.base,
) {
    suspend fun resolveRepoUrl(input: String): Result<String> {
        val parsed = parseRepoInput(input)
            ?: return failure(
                ExtensionErrorKind.InvalidInput,
                "Not a repository link or code: $input"
            )
        return when (parsed) {
            is RepoInput.Direct -> Result.success(parsed.url)
            is RepoInput.ShortCode -> resolveShortCode(parsed)
        }
    }

    private suspend fun resolveShortCode(code: RepoInput.ShortCode): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val noRedirect = client.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                val request = Request.Builder()
                    .url("https://${code.service}/${code.code}")
                    .header("User-Agent", USER_AGENT)
                    .build()
                noRedirect.newCall(request).execute().use { response ->
                    val location = response.header("Location")
                        ?: throw ExtensionException(
                            ExtensionErrorKind.InvalidRepository,
                            "Short code ${code.code} did not resolve"
                        )
                    if (location.contains("/404") ||
                        location.removeSuffix("/") == "https://${code.service}"
                    ) {
                        throw ExtensionException(
                            ExtensionErrorKind.InvalidRepository,
                            "Short code ${code.code} was not found"
                        )
                    }
                    location
                }
            }.mapError(ExtensionErrorKind.Network)
        }

    suspend fun fetchRepository(url: String): Result<RepositoryInfo> =
        fetchText(url).mapCatching { text ->
            parseRepositoryJson(text, url)
                ?: throw ExtensionException(
                    ExtensionErrorKind.InvalidRepository,
                    "Repository at $url has no plugin lists"
                )
        }

    suspend fun fetchPlugins(repository: RepositoryInfo): Result<List<SitePluginInfo>> {
        val all = mutableListOf<SitePluginInfo>()
        for (listUrl in repository.pluginLists) {
            val plugins = fetchText(listUrl).mapCatching { text ->
                parsePluginsJson(text)
                    ?: throw ExtensionException(
                        ExtensionErrorKind.InvalidRepository,
                        "Plugin index at $listUrl could not be read"
                    )
            }
            plugins.onSuccess { all.addAll(it) }
                .onFailure { return Result.failure(it) }
        }
        return Result.success(all)
    }

    suspend fun fetchText(url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ExtensionException(
                        ExtensionErrorKind.Network,
                        "HTTP ${response.code} for $url"
                    )
                }
                response.body?.string() ?: ""
            }
        }.mapError(ExtensionErrorKind.Network)
    }

    suspend fun downloadBytes(url: String, maxBytes: Long = MAX_PLUGIN_BYTES): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw ExtensionException(
                            ExtensionErrorKind.Network,
                            "HTTP ${response.code} for $url"
                        )
                    }
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    if (bytes.size > maxBytes) {
                        throw ExtensionException(
                            ExtensionErrorKind.InvalidPackage,
                            "Extension file is too large (${bytes.size} bytes)"
                        )
                    }
                    bytes
                }
            }.mapError(ExtensionErrorKind.Network)
        }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36"
        const val MAX_PLUGIN_BYTES: Long = 50L * 1024L * 1024L

        fun parseRepoInput(input: String): RepoInput? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            for (prefix in listOf("cloudstreamrepo://", "https://cs.repo/", "https://cs.repo?")) {
                if (lower.startsWith(prefix)) {
                    val rest = trimmed.substring(prefix.length).trim()
                    if (rest.isEmpty()) return null
                    return RepoInput.Direct(
                        if (rest.startsWith("http://") || rest.startsWith("https://")) rest
                        else "https://$rest"
                    )
                }
            }
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                return RepoInput.Direct(trimmed)
            }
            if (trimmed.matches(Regex("^[A-Za-z0-9!_-]+$"))) {
                return if (trimmed.startsWith("!")) {
                    RepoInput.ShortCode(trimmed.removePrefix("!"), "py.md")
                } else {
                    RepoInput.ShortCode(trimmed, "cutt.ly")
                }
            }
            return null
        }

        fun parseRepositoryJson(text: String, sourceUrl: String): RepositoryInfo? =
            runCatching {
                val repo = mapper.readValue<RepositoryInfo>(text)
                if (repo.pluginLists.isEmpty()) null
                else repo.copy(sourceUrl = sourceUrl)
            }.getOrNull()

        fun parsePluginsJson(text: String): List<SitePluginInfo>? =
            runCatching {
                mapper.readValue<List<SitePluginInfo>>(text)
                    .filter { it.internalName.isNotBlank() && it.url.isNotBlank() }
            }.getOrNull()

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /**
         * True when [expected] (sha256-<hex> or bare hex) matches [bytes].
         * A missing hash cannot be verified and returns false; callers
         * decide whether an unverifiable index entry may install.
         */
        fun verifyHash(expected: String?, bytes: ByteArray): Boolean {
            val wanted = expected?.trim()?.lowercase()
                ?.removePrefix("sha256-")?.takeIf { it.isNotBlank() }
                ?: return false
            return wanted == sha256Hex(bytes)
        }
    }
}

internal fun <T> failure(kind: ExtensionErrorKind, message: String): Result<T> =
    Result.failure(ExtensionException(kind, message))

internal fun <T> Result<T>.mapError(kind: ExtensionErrorKind): Result<T> =
    fold(
        onSuccess = { Result.success(it) },
        onFailure = { error ->
            if (error is ExtensionException) Result.failure(error)
            else Result.failure(
                ExtensionException(kind, error.message ?: error.javaClass.simpleName, error)
            )
        }
    )
