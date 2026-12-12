package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response

class UncaughtExceptionInterceptor private constructor() : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = throw Exception("Stub!")
}
