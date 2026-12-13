package com.aistudio.cinemios.fxtyr.utils

import android.util.Log
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import retrofit2.HttpException

private const val TAG = "ErrorMessages"

/**
 * A short Arabic message for a failure the user can see. Network problems are
 * mapped to plain Arabic; the raw exception text only goes to Log, never to
 * the UI, so a failed call cannot print "Unable to resolve host" on screen.
 */
fun userMessageFor(
    error: Throwable?,
    fallback: String = "تعذر إكمال العملية، حاول مرة أخرى"
): String {
    Log.w(TAG, "request failed: ${error?.javaClass?.simpleName}", error)
    return when (error) {
        null -> fallback
        is UnknownHostException -> "لا يوجد اتصال بالإنترنت، تحقق من الشبكة وحاول مرة أخرى"
        is SocketTimeoutException -> "الاتصال بطيء، حاول مرة أخرى"
        is InterruptedIOException -> "انتهت مهلة الاتصال، حاول مرة أخرى"
        is ConnectException, is PortUnreachableException -> "تعذر الاتصال بالخادم، حاول مرة أخرى"
        is SSLException -> "تعذر تأمين الاتصال، حاول مرة أخرى"
        is SocketException -> "انقطع الاتصال، تحقق من الشبكة وحاول مرة أخرى"
        is HttpException -> when (error.code()) {
            404 -> "لم يتم العثور على المحتوى المطلوب"
            in 500..599 -> "الخادم لا يستجيب الآن، حاول بعد قليل"
            else -> fallback
        }
        is IOException -> "تعذر تحميل البيانات، تحقق من اتصالك وحاول مرة أخرى"
        else -> fallback
    }
}
