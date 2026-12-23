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

        @Suppress("UNCHECKED_CAST")
        fun <T> getKey(key: String, defValue: T? = null): T? {
            val prefs = prefs() ?: return defValue
            if (!prefs.contains(key)) return defValue
            val value: Any? = when (defValue) {
                is Int -> prefs.getInt(key, defValue)
                is Long -> prefs.getLong(key, defValue)
                is Boolean -> prefs.getBoolean(key, defValue)
                is Float -> prefs.getFloat(key, defValue)
                else -> prefs.getString(key, defValue as? String)
            }
            return value as? T ?: defValue
        }

        fun removeKey(key: String) {
            prefs()?.edit()?.remove(key)?.apply()
        }
    }
}
