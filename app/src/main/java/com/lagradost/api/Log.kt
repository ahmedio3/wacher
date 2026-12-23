package com.lagradost.api

/** Logging facade extensions call; forwards to Android Log. */
object Log {
    fun e(tag: String, message: String) {
        android.util.Log.e(tag, message)
    }

    fun w(tag: String, message: String) {
        android.util.Log.w(tag, message)
    }

    fun d(tag: String, message: String) {
        android.util.Log.d(tag, message)
    }

    fun i(tag: String, message: String) {
        android.util.Log.i(tag, message)
    }
}
