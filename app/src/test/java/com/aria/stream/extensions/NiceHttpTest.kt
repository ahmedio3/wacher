package com.aria.stream.extensions

import com.lagradost.nicehttp.Requests
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** nicehttp over a fake transport: no network, same request shaping. */
class NiceHttpTest {

    private fun fakeRequests(
        capture: (okhttp3.Request) -> Unit,
        body: String,
        code: Int = 200,
        headers: Map<String, String> = emptyMap(),
    ): Requests {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            capture(request)
            val builder = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("OK")
                .body(body.toResponseBody("text/html".toMediaType()))
            for ((key, value) in headers) builder.header(key, value)
            builder.build()
        }
        // A bare client for the fake transport only: deriving from
        // HttpClients.base would keep its debug Log interceptor, which
        // throws on the unit-test android stub.
        val client = okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build()
        return Requests(baseClient = client).apply {
            defaultHeaders = mapOf("user-agent" to "TestAgent")
        }
    }

    @Test
    fun getSendsHeadersRefererParamsAndParsesDocument() = runBlocking {
        var seen: okhttp3.Request? = null
        val requests = fakeRequests(
            capture = { seen = it },
            body = "<html><body><a class='ep' href='/watch/1'>Episode 1</a></body></html>",
            headers = mapOf("Set-Cookie" to "session=abc; Path=/"),
        )
        val response = requests.get(
            "https://example.com/show",
            headers = mapOf("x-test" to "1"),
            referer = "https://example.com/",
            params = mapOf("page" to "2"),
        )
        assertEquals(200, response.code)
        assertTrue(response.text.contains("Episode 1"))
        assertEquals(
            "/watch/1",
            response.document.selectFirst("a.ep")!!.attr("href")
        )
        assertEquals("abc", response.cookies["session"])
        val request = seen!!
        assertEquals("https://example.com/show?page=2", request.url.toString())
        assertEquals("TestAgent", request.header("user-agent"))
        assertEquals("1", request.header("x-test"))
        assertEquals("https://example.com/", request.header("referer"))
    }

    @Test
    fun postSendsFormDataAndCookies() = runBlocking {
        var seen: okhttp3.Request? = null
        val requests = fakeRequests(capture = { seen = it }, body = "done")
        val response = requests.post(
            "https://example.com/search",
            data = mapOf("q" to "mashle"),
            cookies = mapOf("lang" to "ar"),
        )
        assertEquals("done", response.text)
        val request = seen!!
        assertEquals("POST", request.method)
        assertEquals("lang=ar", request.header("cookie"))
        val buffer = okio.Buffer()
        request.body!!.writeTo(buffer)
        assertEquals("q=mashle", buffer.readUtf8())
    }

    @Test
    fun headReturnsCodeAndHeaders() = runBlocking {
        val requests = fakeRequests(
            capture = {},
            body = "",
            headers = mapOf("Content-Length" to "1234"),
        )
        val response = requests.head("https://example.com/file.mp4", timeout = 3)
        assertEquals(200, response.code)
        assertEquals(1234L, response.size)
    }
}
