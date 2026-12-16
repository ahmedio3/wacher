package com.aria.stream.utils

import android.content.Context
import android.os.Build
import android.util.Log
import com.aria.stream.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.android.gms.tasks.Tasks
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * Writes crashes and handled errors to the `crashes` collection, one document
 * per event, so the admin page can list them.
 *
 * Two rules keep it quiet: at most [MAX_REPORTS_PER_LAUNCH] documents per run of
 * the app, and the same stack is never sent twice in one session. Nothing
 * personal is sent beyond the account id and email that the report needs to say
 * whose install it came from.
 */
object CrashFirestore {

    private const val TAG = "CrashFirestore"
    private const val COLLECTION = "crashes"
    private const val MAX_REPORTS_PER_LAUNCH = 5
    private const val MAX_STACK = 8_000
    private const val MAX_MESSAGE = 1_000

    private val seen = Collections.synchronizedSet(HashSet<String>())
    private var sent = 0

    @Volatile private var appContext: Context? = null

    fun install(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * Records one event. [fatal] is true only on the way out of a crashing
     * process, where the write gets a short moment to land before it dies.
     */
    fun report(
        kind: String,
        throwable: Throwable,
        message: String? = null,
        fatal: Boolean = false
    ) {
        try {
            if (sent >= MAX_REPORTS_PER_LAUNCH) return
            val text = (message ?: throwable.message ?: throwable.javaClass.name).take(MAX_MESSAGE)
            val stack = sanitize(Log.getStackTraceString(throwable)).take(MAX_STACK)
            // The same stack in the same session is one event, not ten.
            val key = stack.take(300) + "|" + text
            if (!seen.add(key)) return
            sent++
            val document = buildDocument(kind, text, stack)
            val task = FirebaseFirestore.getInstance()
                .collection(COLLECTION)
                .document()
                .set(document)
            if (fatal) {
                // Firestore keeps the write in its local queue as soon as set()
                // returns, so the next launch sends it even if this fails.
                try {
                    Tasks.await(task, 1_200, TimeUnit.MILLISECONDS)
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
            // Reporting must never change what happens to the crash.
        }
    }

    /** The exact shape the admin page reads. Field names are part of that contract. */
    private fun buildDocument(kind: String, message: String, stack: String): Map<String, Any?> {
        val user = try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Throwable) {
            null
        }
        return mapOf(
            "kind" to kind,
            "message" to message,
            "stackTrace" to stack,
            "uid" to user?.uid,
            "email" to user?.email,
            "versionName" to BuildConfig.VERSION_NAME,
            "versionCode" to BuildConfig.VERSION_CODE,
            "deviceModel" to Build.MODEL,
            "androidVersion" to Build.VERSION.RELEASE,
            "sdkInt" to Build.VERSION.SDK_INT,
            "route" to AppRoute.current,
            "occurredAt" to FieldValue.serverTimestamp(),
            "appVersionBuild" to BuildConfig.BUILD_ID
        )
    }

    /**
     * Strips the install's own file paths out of a stack. The app's storage
     * location says nothing about the crash and does not belong in a report.
     */
    private fun sanitize(stack: String): String =
        stack.replace(Regex("(/data/[^\\s:]+)|(/storage/[^\\s:]+)"), "<path>")
}
