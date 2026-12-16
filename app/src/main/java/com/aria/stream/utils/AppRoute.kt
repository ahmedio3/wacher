package com.aria.stream.utils

/**
 * The navigation route the app is showing right now, so a crash report can say
 * which screen it happened on. Only the route name is kept: no content, no
 * titles, nothing about the person using the app.
 */
object AppRoute {
    @Volatile
    var current: String? = null
}
