package com.aria.stream.utils

import android.util.Log
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import com.google.firebase.auth.FirebaseAuthException
import retrofit2.HttpException

private const val TAG = "ErrorMessages"

/**
 * A short Arabic message for a failure the user can see. Network problems are
 * mapped to plain Arabic; the raw exception text only goes to Log, never to
 * the UI, so a failed call cannot print "Unable to resolve host" on screen.
 */
/**
 * An exception that already carries the line the user should read, for the
 * places where the code knows exactly what happened and has written it.
 */
open class UserMessageException(message: String) : Exception(message)

fun userMessageFor(
    error: Throwable?,
    fallback: String = "تعذر إكمال العملية، حاول مرة أخرى"
): String {
    Log.w(TAG, "request failed: ${error?.javaClass?.simpleName}", error)
    return when (error) {
        null -> fallback
        is UserMessageException -> error.message ?: fallback
        is NoNetworkException -> NetworkMonitor.OFFLINE_MESSAGE
        is UnknownHostException -> NetworkMonitor.OFFLINE_MESSAGE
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

/**
 * A short Arabic line for a sign-in failure. Firebase auth codes are mapped;
 * anything else falls back to the network mapping. The raw error is logged.
 */
fun authMessageFor(error: Throwable?): String {
    Log.w(TAG, "auth failed: ${error?.javaClass?.simpleName}", error)
    if (error is FirebaseAuthException) {
        when (error.errorCode) {
            "ERROR_INVALID_EMAIL" -> return "صيغة البريد الإلكتروني غير صحيحة"
            "ERROR_WRONG_PASSWORD" -> return "كلمة المرور غير صحيحة"
            "ERROR_USER_NOT_FOUND" -> return "لا يوجد حساب بهذا البريد الإلكتروني"
            "ERROR_USER_DISABLED" -> return "هذا الحساب موقوف، تواصل مع الدعم"
            "ERROR_TOO_MANY_REQUESTS" -> return "محاولات كثيرة، حاول بعد قليل"
            "ERROR_NETWORK_REQUEST_FAILED" -> return "لا يوجد اتصال بالإنترنت، تحقق من الشبكة وحاول مرة أخرى"
            "ERROR_EMAIL_ALREADY_IN_USE" -> return "هذا البريد الإلكتروني مستخدم في حساب آخر"
            "ERROR_WEAK_PASSWORD" -> return "كلمة المرور ضعيفة، استخدم ٦ أحرف على الأقل"
            "ERROR_OPERATION_NOT_ALLOWED" -> return "تسجيل الدخول بهذه الطريقة غير متاح حاليًا"
        }
    }
    val name = error?.javaClass?.simpleName.orEmpty()
    if (name.contains("Cancellation") || name.contains("Canceled")) {
        return "لم يتم اختيار حساب جوجل، حاول مرة أخرى"
    }
    if (name.contains("NoCredential")) {
        return "لا يوجد حساب جوجل محفوظ على هذا الجهاز، أضف حسابًا ثم حاول مرة أخرى"
    }
    return userMessageFor(error, "تعذر إكمال تسجيل الدخول، حاول مرة أخرى")
}
