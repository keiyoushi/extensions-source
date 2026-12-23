package eu.kanade.tachiyomi.extension.ru.webofcomics

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

internal fun checkPageInterceptor(chain: Interceptor.Chain): Response {
    val response = chain.proceed(chain.request())
    if (response.code == 404 && "/antibot8/" in response.peekBody(64 * 1024).string()) {
        response.close()
        throw IOException("Пройдите проверку сайта в WebView")
    }
    return response
}
