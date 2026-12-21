package com.aria.stream.utils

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

    // Stream and download URLs carry signed tokens in their query strings.
    // A report only needs the host and path to identify the failing source;
    // the query and fragment are credentials and never leave the phone.
    private val URL_WITH_QUERY_OR_FRAGMENT =
        Regex("""(?i)\bhttps?://[^\s"'<>]+""")

    @Volatile private var appContext: android.content.Context? = null
    @Volatile private var installedVersion: String = ""
    @Volatile private var installedVersionCode: Int = 0
    @Volatile private var installedPackage: String = ""

    /** Installs the handler. Safe to call once, from Application.onCreate. */
    fun install(
        context: android.content.Context,
        appVersion: String,
        versionCode: Int
    ) {
        appContext = context.applicationContext
        installedVersion = appVersion
        installedVersionCode = versionCode
        installedPackage = context.packageName
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                Log.e(TAG, "uncaught exception on ${thread.name}: ${throwable.javaClass.name} ${sanitizeReportText(throwable.message ?: "")}")
                send(appVersion, versionCode, thread.name, throwable)
            } catch (_: Throwable) {
                // Reporting must never change what happens to the crash.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Removes query strings and fragments from every URL in [text]. Other
     * text is left alone, so an exception message stays recognisable while
     * signed stream/download parameters are kept out of reports and logs.
     */
    fun sanitizeReportText(text: String): String =
        URL_WITH_QUERY_OR_FRAGMENT.replace(text) { match ->
            match.value.substringBefore('?').substringBefore('#')
        }

    /**
     * Reports a handled error through the same endpoint, marked non-fatal, so a
     * failure that the app recovered from is still visible in one place. It runs
     * on its own thread and never blocks the caller.
     */
    fun nonFatal(
        context: android.content.Context?,
        throwable: Throwable,
        note: String? = null
    ) {
        try {
            val ctx = context?.applicationContext ?: appContext ?: return
            var versionName = installedVersion
            var versionCode = installedVersionCode
            if (ctx != null) {
                try {
                    val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                    versionName = info.versionName ?: versionName
                    @Suppress("DEPRECATION")
                    versionCode = info.versionCode
                    installedPackage = ctx.packageName
                } catch (_: Exception) {
                }
            }
            Log.w(TAG, "non-fatal: ${throwable.javaClass.simpleName} ${sanitizeReportText(throwable.message ?: "")}")
            val payload = JSONObject(buildPayload(versionName, versionCode, "non-fatal", throwable))
            // The site shows the message, not the note, so the note is carried in
            // the message itself: a report that cannot say where it came from is
            // not worth sending.
            if (!note.isNullOrBlank()) {
                payload.put("message", sanitizeReportText("[${sanitizeReportText(note)}] ${throwable.message ?: ""}"))
            }
            val body = payload
                .put("severity", "non-fatal")
                .put("note", sanitizeReportText(note ?: ""))
                .toString()
            thread(name = "non-fatal-reporter", isDaemon = true) { post(body) }
        } catch (_: Throwable) {
            // Reporting must never affect the code that called it.
        }
    }

    /** Convenience for call sites that have no context at hand. */
    fun nonFatal(throwable: Throwable, note: String? = null) =
        nonFatal(appContext, throwable, note)

    /** Builds the JSON body. Kept separate so it can be checked without a network. */
    fun buildPayload(
        appVersion: String,
        versionCode: Int,
        threadName: String,
        throwable: Throwable,
        timestamp: String = nowIso8601(),
        packageName: String = currentPackageName()
    ): String {
        val json = JSONObject()
        // The application id says which app this is: the old com.aistudio.cinemios.fxtyr
        // or ARIA's com.aria.stream. Without it a report from the two installs looks
        // identical. versionName is the human version; appVersion is kept for the
        // server, which has always read that field.
        json.put("packageName", packageName)
        json.put("versionName", appVersion)
        json.put("appVersion", appVersion)
        json.put("versionCode", versionCode)
        json.put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        json.put("android", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        json.put("timestamp", timestamp)
        json.put("thread", threadName)
        json.put("exception", throwable.javaClass.name)
        json.put("stack", sanitizeReportText(Log.getStackTraceString(throwable)))
        json.put("message", sanitizeReportText(throwable.message ?: ""))
        // Which screen it happened on. The route name only: no titles, no
        // content, and nothing that identifies the person using the app.
        json.put("route", AppRoute.current ?: "")
        return json.toString()
    }

    private fun post(body: String) {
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

    private fun send(appVersion: String, versionCode: Int, threadName: String, throwable: Throwable) {
        val body = buildPayload(appVersion, versionCode, threadName, throwable)
        val worker = thread(name = "crash-reporter", isDaemon = true) { post(body) }
        // Wait for the report, but never longer than the budget: a crash must
        // still finish in about five seconds.
        worker.join(TIMEOUT_MS.toLong())
    }

    /** The application id, taken from the install and falling back to the live package. */
    private fun currentPackageName(): String {
        val fromInstall = installedPackage
        if (fromInstall.isNotBlank()) return fromInstall
        val ctx = appContext ?: return ""
        return try {
            ctx.packageName
        } catch (_: Throwable) {
            ""
        }
    }

    private fun nowIso8601(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date())
}
