package eu.kanade.tachiyomi.extension.en.batcave

import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.toJsonString
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.minutes

class ReaderImageInterceptor(private val baseUrl: String) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (comicId, chapterId) = IMAGE_PATH.matchEntire(request.url.encodedPath)?.destructured
            ?: return chain.proceed(request)

        val image = try {
            runWebViewBlocking<String>(chain.call(), timeout = 2.minutes) {
                userAgent = request.header("User-Agent")!!
                webMessageBridge("reader", setOf(baseUrl)) { resolve(it) }
                onPageFinished { evaluateJs(imageScript(request.url.toString())) }
                loadData("$baseUrl/reader/$comicId/$chapterId", """<link rel="icon" href="data:,">""")
            }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(IMAGE_ERROR, e)
        }
        if (image.isEmpty()) throw IOException(IMAGE_ERROR)

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_2)
            .code(200)
            .message("")
            .body(Base64.decode(image).toResponseBody())
            .build()
    }

    private fun imageScript(url: String) = """
        (async () => {
            const response = await fetch(${url.toJsonString()}, { referrerPolicy: 'no-referrer-when-downgrade' });
            if (!response.ok) throw new Error(response.status);
            const blob = await response.blob();
            const file = new FileReader();
            file.onload = () => window.reader.postMessage(file.result.split(',')[1] ?? '');
            file.readAsDataURL(blob);
        })().catch(() => window.reader.postMessage(''));
    """.trimIndent()

    companion object {
        private const val IMAGE_ERROR = "Page didn't load, retry or open the chapter in WebView"

        // /img/<server>/<comic>/<chapter>/<file>, without the server for recent uploads
        private val IMAGE_PATH = Regex("""/img/(?:\d+/)?(\d+)/(\d+)/[^/]+""")
    }
}
