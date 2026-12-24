package com.aria.stream.ui.theme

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
    LikeBackButton("back_button", "مثل زر الرجوع");

    companion object {
        fun fromKey(value: String?): FloatingMenuStyle =
            entries.firstOrNull { it.key == value } ?: White
    }
}

const val FLOATING_MENU_STYLE_KEY = com.aria.stream.utils.PrefsKeys.FLOATING_MENU_STYLE

val LocalFloatingMenuStyle = compositionLocalOf { FloatingMenuStyle.White }

fun readFloatingMenuStyle(context: Context): FloatingMenuStyle =
    FloatingMenuStyle.fromKey(
        com.aria.stream.utils.AriaPrefs.get(context)
            .getString(FLOATING_MENU_STYLE_KEY, FloatingMenuStyle.White.key)
    )

fun writeFloatingMenuStyle(context: Context, style: FloatingMenuStyle) {
    com.aria.stream.utils.AriaPrefs.get(context)
        .edit()
        .putString(FLOATING_MENU_STYLE_KEY, style.key)
        .apply()
}
