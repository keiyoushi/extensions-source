package eu.kanade.tachiyomi.extension.uk.faust

import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.longOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.xorInPlace
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AuthInterceptor(
    private val clientProvider: () -> OkHttpClient,
    private val baseUrlProvider: () -> String,
) : Interceptor {

    private val domain: HttpUrl get() = baseUrlProvider().toHttpUrl()

    private val secretBytes by lazy {
        try {
            val b64 = SIGNING_SECRET_B64.replace(Regex("""\s+"""), "").replace("-", "+").replace("_", "/")
            val padded = b64.padEnd(b64.length + ((4 - (b64.length % 4)) % 4), '=')
            Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(padded).decodeToString().trim().encodeToByteArray()
        } catch (_: Exception) {
            byteArrayOf()
        }
    }

    @Volatile private var accessToken: String? = null

    @Volatile private var tokenExpiresAt: Long = 0L

    override fun intercept(chain: Interceptor.Chain): Response {
        var originalRequest = chain.request()
        val url = originalRequest.url

        if (!clientProvider().cookieJar.loadForRequest(domain).any { it.name == "refresh_token" }) {
            return chain.proceed(originalRequest)
        }

        if (url.host != domain.host || !url.encodedPath.startsWith("/api") || url.encodedPath == AUTH_PATH) {
            return chain.proceed(originalRequest)
        }

        val currentToken = getValidAccessToken()
        val timestamp = Clock.System.now().epochSeconds.toString()
        val pathAndQuery = url.encodedPath + if (url.encodedQuery != null) "?${url.encodedQuery}" else ""
        val signature = sign("$timestamp:$pathAndQuery")

        val requestBuilder = originalRequest.newBuilder()
            .header(HEADER_TIMESTAMP, timestamp)
            .header(HEADER_SIGN, signature)
            .header(HEADER_OBFUSCATION, OBFUSCATION_MODE)

        if (!currentToken.isNullOrEmpty() && !url.encodedPath.contains("/authentication/")) {
            requestBuilder.header(HEADER_AUTH, "Bearer $currentToken")
        }

        originalRequest = requestBuilder.build()
        var response = chain.proceed(originalRequest)

        // Handle 401 Unauthorized -> Refresh token and retry once
        if (response.code == 401 && !url.encodedPath.contains("/authentication/")) {
            response.close()
            synchronized(this) {
                val freshToken = refreshAccessToken()
                if (!freshToken.isNullOrEmpty()) {
                    val retryTimestamp = Clock.System.now().epochSeconds.toString()
                    val retrySignature = sign("$retryTimestamp:$pathAndQuery")
                    val retryRequest = originalRequest.newBuilder()
                        .header(HEADER_TIMESTAMP, retryTimestamp)
                        .header(HEADER_SIGN, retrySignature)
                        .header(HEADER_AUTH, "Bearer $freshToken")
                        .build()
                    response = chain.proceed(retryRequest)
                }
            }
        }

        // Handle XOR obfuscation response
        if (response.header(HEADER_RESP_OBFUSCATED)?.lowercase() == OBFUSCATION_MODE) {
            val responseTs = response.header(HEADER_RESP_TIMESTAMP)
                ?: response.request.header(HEADER_TIMESTAMP)
                ?: timestamp
            val responseBodyBytes = response.body.bytes()
            val decodedBytes = xorDecrypt(responseBodyBytes, responseTs, secretBytes)
            val decryptedResponseBody = decodedBytes.toResponseBody(JSON_MEDIA_TYPE)

            return response.newBuilder()
                .removeHeader(HEADER_RESP_OBFUSCATED)
                .removeHeader(HEADER_RESP_TIMESTAMP)
                .header(HEADER_CONTENT, JSON_CONTENT_TYPE)
                .body(decryptedResponseBody)
                .build()
        }

        return response
    }

    private fun getValidAccessToken(): String? {
        val currentToken = accessToken
        if (!currentToken.isNullOrEmpty() && Clock.System.now().plus(60.seconds).epochSeconds < tokenExpiresAt) {
            return currentToken
        }
        return synchronized(this) {
            val freshToken = accessToken
            if (!freshToken.isNullOrEmpty() && Clock.System.now().plus(60.seconds).epochSeconds < tokenExpiresAt) {
                freshToken
            } else {
                refreshAccessToken()
            }
        }
    }

    private fun refreshAccessToken(): String? {
        val url = "${baseUrlProvider()}$AUTH_PATH"
        val timestamp = Clock.System.now().epochSeconds.toString()
        val signature = sign("$timestamp:$AUTH_PATH")

        val request = Request.Builder()
            .url(url)
            .post(EMPTY_POST_BODY)
            .header(HEADER_TIMESTAMP, timestamp)
            .header(HEADER_SIGN, signature)
            .header(HEADER_OBFUSCATION, OBFUSCATION_MODE)
            .header(HEADER_CONTENT, JSON_CONTENT_TYPE)
            .fetch(Fetch.XHR)
            .build()

        return try {
            clientProvider().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null

                val bodyBytes = response.body.bytes()
                val bodyString = if (response.header(HEADER_RESP_OBFUSCATED)?.lowercase() == OBFUSCATION_MODE) {
                    val respTs = response.header(HEADER_RESP_TIMESTAMP) ?: timestamp
                    xorDecrypt(bodyBytes, respTs, secretBytes)
                } else {
                    bodyBytes
                }.decodeToString()

                val tokenDto = bodyString.parseAs<AuthResponseDto>()
                if (tokenDto.token.isNotEmpty()) {
                    accessToken = tokenDto.token
                    tokenExpiresAt = decodeJwtExpiration(tokenDto.token)
                    accessToken
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeJwtExpiration(token: String): Long = try {
        val parts = token.split(".")
        if (parts.size > 1) {
            val base64Payload = parts[1].replace("-", "+").replace("_", "/")
            val padded = base64Payload.padEnd(base64Payload.length + ((4 - (base64Payload.length % 4)) % 4), '=')
            val payloadJson = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(padded).decodeToString()
            val jsonObject = payloadJson.parseAs<JsonObject>()
            jsonObject["exp"]?.longOrNull ?: Clock.System.now().plus(20.minutes).epochSeconds
        } else {
            Clock.System.now().plus(20.minutes).epochSeconds
        }
    } catch (_: Exception) {
        Clock.System.now().plus(20.minutes).epochSeconds
    }

    private fun sign(data: String): String {
        if (secretBytes.isEmpty()) return ""
        return data.hmacSha256(secretBytes).toHexString()
    }

    private fun xorDecrypt(cipherBytes: ByteArray, timestamp: String, secret: ByteArray): ByteArray {
        if (secret.isEmpty()) return cipherBytes
        val key = ("$timestamp:".encodeToByteArray() + secret).sha256()
        return cipherBytes.xorInPlace(key)
    }

    companion object {
        private const val SIGNING_SECRET_B64 = "WmgrUEwlWlN9K3FqVyc0bTtIJ3ZtaEAjXSh3"
        private const val HEADER_SIGN = "X-Request-Sign"
        private const val HEADER_TIMESTAMP = "X-Request-Timestamp"
        private const val HEADER_OBFUSCATION = "X-Json-Obfuscation"
        private const val HEADER_RESP_OBFUSCATED = "X-Response-Obfuscated"
        private const val HEADER_RESP_TIMESTAMP = "X-Response-Timestamp"
        private const val HEADER_AUTH = "Authorization"
        private const val HEADER_CONTENT = "Content-Type"
        private const val OBFUSCATION_MODE = "xor-v1"
        private const val AUTH_PATH = "/api/authentication/refresh"
        private const val JSON_CONTENT_TYPE = "application/json; charset=utf-8"
        private val JSON_MEDIA_TYPE = JSON_CONTENT_TYPE.toMediaType()
        private val EMPTY_POST_BODY = "{}".toRequestBody(JSON_MEDIA_TYPE)
    }
}

@Serializable
class AuthResponseDto(
    val token: String,
)
