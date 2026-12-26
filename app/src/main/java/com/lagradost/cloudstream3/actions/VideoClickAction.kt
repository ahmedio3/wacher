package com.lagradost.cloudstream3.actions

/** Minimal stand-in so extensions that register one still link. */
abstract class VideoClickAction {
    abstract val name: String
    var sourcePlugin: String? = null
}

object VideoClickActionHolder {
    val allVideoClickActions: MutableList<VideoClickAction> = mutableListOf()
}
