package com.aistudio.cinemios.fxtyr.utils

import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Reports an uncaught exception to the app's own endpoint, in addition to
 * Crashlytics. The report is fire-and-forget: it runs on its own thread with a
 * five second budget and then hands the exception to the previous handler, so
 * it can never keep the app alive or change how a crash ends.
 */
object CrashReporter {

    private const val TAG = "CrashReporter"
    private const val ENDPOINT = "https://wacher-app.vercel.app/api/crash"
    private const val TIMEOUT_MS = 5_000

    /** Installs the handler. Safe to call once, from Application.onCreate. */
    fun install(appVersion: String, versionCode: Int) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                Log.e(TAG, "uncaught exception on ${thread.name}", throwable)
                send(appVersion, versionCode, thread.name, throwable)
            } catch (_: Throwable) {
                // Reporting must never change what happens to the crash.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    /** Builds the JSON body. Kept separate so it can be checked without a network. */
    fun buildPayload(
        appVersion: String,
        versionCode: Int,
        threadName: String,
        throwable: Throwable,
        timestamp: String = nowIso8601()
    ): String {
        val json = JSONObject()
        json.put("appVersion", appVersion)
        json.put("versionCode", versionCode)
        json.put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        json.put("android", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        json.put("timestamp", timestamp)
        json.put("thread", threadName)
        json.put("exception", throwable.javaClass.name)
        json.put("stack", Log.getStackTraceString(throwable))
        json.put("message", throwable.message ?: "")
        return json.toString()
    }

    private fun send(appVersion: String, versionCode: Int, threadName: String, throwable: Throwable) {
        val body = buildPayload(appVersion, versionCode, threadName, throwable)
        val worker = thread(name = "crash-reporter", isDaemon = true) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
                val code = connection.responseCode
                Log.i(TAG, "crash report sent, HTTP $code")
            } catch (e: Throwable) {
                Log.w(TAG, "crash report failed", e)
            } finally {
                connection?.disconnect()
            }
        }
        // Wait for the report, but never longer than the budget: a crash must
        // still finish in about five seconds.
        worker.join(TIMEOUT_MS.toLong())
    }

    private fun nowIso8601(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date())
}
