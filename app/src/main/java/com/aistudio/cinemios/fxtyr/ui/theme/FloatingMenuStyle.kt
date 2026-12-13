package com.aistudio.cinemios.fxtyr.ui.theme

import android.content.Context
import androidx.compose.runtime.compositionLocalOf

/**
 * What the light theme paints the floating menu and the capsule with. The dark
 * theme always uses [MenuSurfaceDark]; this only picks between the two light
 * surfaces, and it is read through [LocalFloatingMenuStyle] so the menu does not
 * need a ViewModel or a rebuild of the tree when the setting changes.
 */
enum class FloatingMenuStyle(val key: String, val label: String) {
    White("white", "أبيض"),
    LikeBackButton("back_button", "زي زر الرجوع");

    companion object {
        fun fromKey(value: String?): FloatingMenuStyle =
            entries.firstOrNull { it.key == value } ?: White
    }
}

const val WATCHERA_PREFS = "watchera_prefs"
const val FLOATING_MENU_STYLE_KEY = "floating_menu_style"

val LocalFloatingMenuStyle = compositionLocalOf { FloatingMenuStyle.White }

fun readFloatingMenuStyle(context: Context): FloatingMenuStyle =
    FloatingMenuStyle.fromKey(
        context.getSharedPreferences(WATCHERA_PREFS, Context.MODE_PRIVATE)
            .getString(FLOATING_MENU_STYLE_KEY, FloatingMenuStyle.White.key)
    )

fun writeFloatingMenuStyle(context: Context, style: FloatingMenuStyle) {
    context.getSharedPreferences(WATCHERA_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(FLOATING_MENU_STYLE_KEY, style.key)
        .apply()
}
