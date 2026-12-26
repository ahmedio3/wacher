package com.lagradost.cloudstream3.syncproviders.providers

import com.lagradost.cloudstream3.USER_AGENT

/** Header set some extensions borrow for OpenSubtitles requests. */
class OpenSubtitlesApi {
    companion object {
        val headers: Map<String, String>
            get() = mapOf(
                "user-agent" to USER_AGENT,
                "x-user-agent" to "trailers.to-UA",
            )
    }
}
