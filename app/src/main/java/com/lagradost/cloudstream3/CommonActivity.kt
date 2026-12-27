package com.lagradost.cloudstream3

import android.app.Activity
import android.content.Context
import android.widget.Toast
import java.lang.ref.WeakReference

/**
 * The foreground activity extensions reach for (WebView solvers, toasts).
 * The host refreshes it whenever it loads extensions or calls a provider;
 * it is weak so a finished activity is never leaked.
 */
object CommonActivity {
    private var activityRef: WeakReference<Activity>? = null

    var activity: Activity?
        get() = activityRef?.get()
        set(value) {
            activityRef = value?.let { WeakReference(it) }
        }

    fun showToast(message: String, duration: Int? = null) {
        val context = activity ?: return
        context.runOnUiThread {
            Toast.makeText(
                context, message, duration ?: Toast.LENGTH_SHORT
            ).show()
        }
    }
}

/**
 * Application holder extensions use for context and small persisted
 * values. Values live in one SharedPreferences file, JSON-encoded for
 * anything that is not a primitive.
 */
class CloudStreamApp {
    companion object {
        private var appContext: Context? = null

        var context: Context?
            get() = appContext
            set(value) {
                appContext = value?.applicationContext
            }

        private fun prefs() = appContext?.getSharedPreferences(
            "cloudstream_extensions", Context.MODE_PRIVATE
        )

        fun setKey(key: String, value: Any?) {
            val editor = prefs()?.edit() ?: return
            when (value) {
                null -> editor.remove(key)
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Float -> editor.putFloat(key, value)
                else -> editor.putString(
                    key,
                    with(com.lagradost.cloudstream3.utils.AppUtils) { value.toJson() }
                )
            }
            editor.apply()
        }

        @OptIn(InternalAPI::class)
        @Suppress("UNCHECKED_CAST")
        fun <T> getKey(key: String, defValue: T? = null): T? {
            val prefs = prefs() ?: return defValue
            if (!prefs.contains(key)) return defValue
            // Read the stored value by its real type first: a typed
            // getter on a differently-typed entry throws
            // ClassCastException, which used to crash extensions that
            // changed a key's type between versions.
            val stored = prefs.all[key]
            val value: Any? = when {
                defValue == null -> stored
                stored == null -> defValue
                defValue::class.isInstance(stored) -> stored
                // setKey JSON-encodes non-primitives; decode them back
                // into the default's type when that is what was asked.
                stored is String && defValue !is String ->
                    runCatching {
                        com.lagradost.cloudstream3.utils.AppUtils
                            .parseJson(stored, defValue::class as kotlin.reflect.KClass<Any>)
                    }.getOrNull() ?: defValue
                stored is Number && defValue is Number -> when (defValue) {
                    is Int -> stored.toInt()
                    is Long -> stored.toLong()
                    is Float -> stored.toFloat()
                    is Double -> stored.toDouble()
                    else -> defValue
                }
                else -> defValue
            }
            return value as? T ?: defValue
        }

        fun removeKey(key: String) {
            prefs()?.edit()?.remove(key)?.apply()
        }
    }
}
