package com.lagradost.cloudstream3.plugins

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.extractorApis

const val PLUGIN_TAG = "PluginInstance"

/**
 * Base class every extension entry point extends. Registration is how an
 * extension hands its providers and extractors to the host; the loader
 * snapshots the registries around [load] to learn what belongs to whom.
 */
abstract class BasePlugin {

    fun registerMainAPI(element: MainAPI) {
        element.sourcePlugin = filename
        synchronized(APIHolder.allProviders) {
            if (APIHolder.allProviders.none { it === element }) {
                APIHolder.allProviders.add(element)
            }
        }
        APIHolder.addPluginMapping(element)
    }

    fun registerExtractorAPI(element: ExtractorApi) {
        element.sourcePlugin = filename
        synchronized(extractorApis) {
            if (extractorApis.none { it === element }) {
                extractorApis.add(element)
            }
        }
    }

    @Throws(Throwable::class)
    open fun beforeUnload() {
    }

    @Throws(Throwable::class)
    open fun load() {
    }

    var filename: String? = null

    /** The manifest.json inside a .cs3 file. */
    class Manifest {
        @JsonProperty("name")
        var name: String? = null

        @JsonProperty("pluginClassName")
        var pluginClassName: String? = null

        @JsonProperty("requiresResources")
        var requiresResources: Boolean = false

        @JsonProperty("version")
        var version: Int? = null
    }
}
