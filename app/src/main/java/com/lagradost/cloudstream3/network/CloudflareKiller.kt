package com.lagradost.cloudstream3.network

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.nicehttp.ExtensionCookieJar
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Interceptor extensions attach when a site sits behind Cloudflare.
 * It replays stored cookies first; on a challenge response it loads
 * the page in a WebView on the user's own network (the same way
 * CloudStream solves it), harvests the clearance cookie into the
 * shared jar, and retries the request once.
 */
class CloudflareKiller : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        val cookieHeader = ExtensionCookieJar.cookieHeaderFor(host)
        val first = if (cookieHeader.isNotBlank() &&
            request.header("cookie") == null
        ) {
            chain.proceed(
                request.newBuilder().header("cookie", cookieHeader).build()
            )
        } else {
            chain.proceed(request)
        }
        if (!isChallenge(first)) return first
        val solved = solve(request.url.toString())
        if (!solved) return first
        val retryCookies = ExtensionCookieJar.cookieHeaderFor(host)
        if (retryCookies.isBlank()) return first
        first.close()
        return chain.proceed(
            request.newBuilder().header("cookie", retryCookies).build()
        )
    }

    /** Cookie + user-agent headers extensions ask for directly. */
    fun getCookieHeaders(url: String): Headers {
        val host = url.toHttpUrlOrNull()?.host ?: ""
        val builder = Headers.Builder().add("user-agent", USER_AGENT)
        val cookies = ExtensionCookieJar.cookieHeaderFor(host)
        if (cookies.isNotBlank()) builder.add("cookie", cookies)
        return builder.build()
    }

    private fun isChallenge(response: Response): Boolean {
        if (response.code != 403 && response.code != 503) return false
        if (response.header("cf-mitigated") != null) return true
        val server = response.header("server")?.lowercase().orEmpty()
        return server.contains("cloudflare")
    }

    private fun solve(url: String): Boolean {
        val activity = CommonActivity.activity ?: return false
        val host = url.toHttpUrlOrNull()?.host ?: return false
        val latch = CountDownLatch(1)
        var solved = false
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val webView = WebView(activity)
                webView.settings.javaScriptEnabled = true
                webView.settings.domStorageEnabled = true
                webView.settings.userAgentString = USER_AGENT
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(webView, true)
                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, pageUrl: String) {
                        val cookies = cookieManager.getCookie(pageUrl)
                        if (!cookies.isNullOrBlank() &&
                            cookies.contains("cf_clearance")
                        ) {
                            storeCookies(host, cookies)
                            solved = true
                            view.destroy()
                            latch.countDown()
                        }
                    }
                }
                webView.loadUrl(url)
                // Poll: the challenge page often finishes without a
                // second onPageFinished once clearance is granted.
                val poller = object : Runnable {
                    var tries = 0
                    override fun run() {
                        if (solved || tries++ > 60) {
                            if (!solved) {
                                runCatching { webView.destroy() }
                                latch.countDown()
                            }
                            return
                        }
                        val cookies = cookieManager.getCookie(url)
                        if (!cookies.isNullOrBlank() &&
                            cookies.contains("cf_clearance")
                        ) {
                            storeCookies(host, cookies)
                            solved = true
                            runCatching { webView.destroy() }
                            latch.countDown()
                            return
                        }
                        Handler(Looper.getMainLooper()).postDelayed(this, 500)
                    }
                }
                Handler(Looper.getMainLooper()).postDelayed(poller, 500)
            }.onFailure { latch.countDown() }
        }
        latch.await(35, TimeUnit.SECONDS)
        return solved
    }

    private fun storeCookies(host: String, cookieHeader: String) {
        val url = "https://$host/".toHttpUrlOrNull() ?: return
        val cookies = cookieHeader.split(';').mapNotNull { pair ->
            val trimmed = pair.trim()
            val eq = trimmed.indexOf('=')
            if (eq <= 0) {
                null
            } else {
                Cookie.Builder()
                    .name(trimmed.substring(0, eq))
                    .value(trimmed.substring(eq + 1))
                    .domain(host)
                    .path("/")
                    .expiresAt(System.currentTimeMillis() + 24 * 60 * 60 * 1000L)
                    .build()
            }
        }
        if (cookies.isNotEmpty()) {
            ExtensionCookieJar.saveFromResponse(url, cookies)
        }
    }
}
