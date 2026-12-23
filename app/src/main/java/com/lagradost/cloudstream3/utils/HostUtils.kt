package com.lagradost.cloudstream3.utils

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** SharedPreferences access extensions expect from the host. */
object DataStore {
    fun getSharedPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences("cloudstream_extensions", Context.MODE_PRIVATE)
}

/** Fire-and-forget IO work with an error hook, as extensions call it. */
object Coroutines {
    fun ioSafe(
        data: Any?,
        block: suspend CoroutineScope.(Any?) -> Unit,
    ): Job = CoroutineScope(Dispatchers.IO).launch {
        try {
            block(data)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            com.lagradost.cloudstream3.mvvm.logError(t)
        }
    }
}
