package com.lagradost.cloudstream3.utils

import com.lagradost.cloudstream3.app

/**
 * Expands an HLS master playlist into one link per variant quality,
 * the way extensions expect when they hand a stream to the host.
 */
class M3u8Helper {
    companion object {
        suspend fun generateM3u8(
            source: String,
            streamUrl: String,
            referer: String,
            quality: Int? = null,
            headers: Map<String, String> = mapOf(),
            name: String = source,
        ): List<ExtractorLink> {
            val playlist = runCatching {
                app.get(streamUrl, headers = headers, referer = referer).text
            }.getOrDefault("")
            val variants = parseVariants(playlist, streamUrl)
            if (variants.isEmpty()) {
                return listOf(
                    ExtractorLink(
                        source = source,
                        name = name,
                        url = streamUrl,
                        referer = referer,
                        quality = quality ?: Qualities.Unknown.value,
                        headers = headers,
                        type = ExtractorLinkType.M3U8,
                    )
                )
            }
            return variants
                .sortedByDescending { it.first }
                .map { (variantQuality, variantUrl) ->
                    ExtractorLink(
                        source = source,
                        name = if (variantQuality > 0) {
                            "$name ${variantQuality}p"
                        } else {
                            name
                        },
                        url = variantUrl,
                        referer = referer,
                        quality = variantQuality.takeIf { it > 0 }
                            ?: quality ?: Qualities.Unknown.value,
                        headers = headers,
                        type = ExtractorLinkType.M3U8,
                    )
                }
        }

        /** (quality, absoluteUrl) per #EXT-X-STREAM-INF variant. */
        internal fun parseVariants(
            playlist: String,
            baseUrl: String,
        ): List<Pair<Int, String>> {
            if (!playlist.contains("#EXT-X-STREAM-INF")) return emptyList()
            val variants = mutableListOf<Pair<Int, String>>()
            var pendingQuality = 0
            for (rawLine in playlist.lineSequence()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("#EXT-X-STREAM-INF") -> {
                        pendingQuality = Regex("""RESOLUTION=\d+x(\d+)""")
                            .find(line)?.groupValues?.get(1)?.toIntOrNull()
                            ?: Regex("""BANDWIDTH=(\d+)""").find(line)
                                ?.groupValues?.get(1)?.toLongOrNull()
                                ?.let { bandwidthQuality(it) }
                            ?: 0
                    }
                    line.isNotEmpty() && !line.startsWith("#") -> {
                        variants.add(pendingQuality to resolve(baseUrl, line))
                        pendingQuality = 0
                    }
                }
            }
            return variants
        }

        private fun bandwidthQuality(bandwidth: Long): Int = when {
            bandwidth >= 5_000_000 -> 1080
            bandwidth >= 2_500_000 -> 720
            bandwidth >= 1_200_000 -> 480
            bandwidth >= 600_000 -> 360
            bandwidth > 0 -> 240
            else -> 0
        }

        private fun resolve(baseUrl: String, relative: String): String =
            runCatching {
                java.net.URI(baseUrl).resolve(relative).toString()
            }.getOrDefault(relative)
    }
}
