package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources
import com.lagradost.cloudstream3.actions.VideoClickAction
import com.lagradost.cloudstream3.actions.VideoClickActionHolder

abstract class Plugin : BasePlugin() {

    /**
     * Called when the extension is loaded, with an Activity context.
     * Extensions that only override the no-arg [load] still work.
     */
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

    fun registerVideoClickAction(element: VideoClickAction) {
        element.sourcePlugin = filename
        VideoClickActionHolder.allVideoClickActions.add(element)
    }

    /**
     * Only filled for extensions that bundle resources. This host refuses
     * those at install time, so it stays null here.
     */
    var resources: Resources? = null

    /** Optional settings entry point; the host may ignore it. */
    var openSettings: ((context: Context) -> Unit)? = null
}
