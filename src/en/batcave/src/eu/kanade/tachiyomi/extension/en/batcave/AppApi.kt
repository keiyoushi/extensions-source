package eu.kanade.tachiyomi.extension.en.batcave

import android.content.SharedPreferences
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.utils.JSON_MEDIA_TYPE
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/** The site's Android app API: signed requests with sealed bodies, in an anonymous session. */
class AppApi(
    private val client: OkHttpClient,
    headers: Headers,
    private val apiUrl: String,
    private val preferences: SharedPreferences,
) {
    private val headers = headers.newBuilder()
        .set("User-Agent", API_USER_AGENT)
        .build()

    // The app caps the challenge call at 3 seconds
    private val challengeClient = client.newBuilder().callTimeout(3.seconds).build()
    private val device by lazy {
        preferences.getString(DEVICE_PREF, null)?.parseAs<Device>()
            ?: Device.create().also { preferences.edit().putString(DEVICE_PREF, it.toJsonString()).apply() }
    }

    private val sessionMutex = Mutex()
    private var session: Session? = null

    /** Seconds the server is ahead of the device. */
    @Volatile
    private var clockOffset = 0L

    suspend fun post(route: String, payload: String): String {
        val session = session()
        return try {
            send(session, route, payload)
        } catch (e: HttpException) {
            when (e.code) {
                401 -> send(session(expired = session), route, payload)
                429 -> throw Exception(LIMIT_REACHED)
                else -> throw e
            }
        }
    }

    private suspend fun session(expired: Session? = null): Session = sessionMutex.withLock {
        session?.takeIf { it !== expired } ?: handshake().also { session = it }
    }

    private suspend fun handshake(retry: Boolean = true): Session {
        val challenge = requestChallenge()
        val exchange = KeyExchange()
        val request = HandshakeRequest(device, exchange.publicKey, Stamp(clockOffset), AospAttestation.generate(challenge), challenge)
        val response = client.post("$apiUrl/v2/handshake", headers, Fetch.NONE, request.toJsonRequestBody(), ensureSuccess = false)
        // The API refuses a clock that is a minute off
        if (retry && response.code == 401) {
            clockOffset = response.use { it.headers.getDate("Date")!!.time / 1000 } - Clock.System.now().epochSeconds
            return handshake(retry = false)
        }
        if (!response.isSuccessful) {
            response.close()
            throw HttpException(response.code)
        }
        return exchange.session(response.parseAs<ApiResponse<HandshakeResponse>>().data, device.id, request.nonce)
    }

    /** The challenge the app asks for before each handshake, bound into the attestation leaf and echoed back. */
    private suspend fun requestChallenge(): String {
        val body = ChallengeRequest(device.id).toJsonRequestBody()
        return challengeClient.post("$apiUrl/v2/handshake/challenge", headers, Fetch.NONE, body)
            .parseAs<ApiResponse<ChallengeResponse>>().data.challenge
    }

    private suspend fun send(session: Session, route: String, payload: String): String {
        val path = "/v2/$route"
        val stamp = Stamp(clockOffset)
        val body = SealedBody(session.seal(payload, stamp, path)).toJsonString()
        val apiHeaders = headers.newBuilder()
            .set("X-BC-Device", device.id)
            .set("X-BC-Session", session.id)
            .set("X-BC-Ts", stamp.seconds.toString())
            .set("X-BC-Nonce", stamp.nonce)
            .set("X-BC-Sig", device.sign("POST", path, stamp.seconds, stamp.nonce, body.sha256Hex()))
            .set("X-BC-VerCode", APP_VERSION_CODE.toString())
            .build()
        val response = client.post(apiUrl + path, apiHeaders, Fetch.NONE, body.toRequestBody(JSON_MEDIA_TYPE))
        return session.open(response.parseAs<SealedBody>().content, stamp)
    }
}

const val LIMIT_REACHED = "Request limit reached, try again later"

private const val DEVICE_PREF = "app_install"
private const val API_USER_AGENT = "okhttp/5.5.1"
