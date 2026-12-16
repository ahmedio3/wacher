package com.aria.stream.utils

/**
 * The screen the app is showing right now, so a crash report can say where it
 * happened. Only the navigation route is kept, never anything on the screen.
 */
object AppRoute {
    @Volatile
    var current: String? = null
}
