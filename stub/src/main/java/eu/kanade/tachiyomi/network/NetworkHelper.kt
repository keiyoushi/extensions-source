package eu.kanade.tachiyomi.network

import android.content.Context
import okhttp3.OkHttpClient

@Suppress("Unused")
class NetworkHelper(context: Context) {

    val client: OkHttpClient = throw Exception("Stub!")

    fun defaultUserAgentProvider(): String = throw Exception("Stub!")
}
