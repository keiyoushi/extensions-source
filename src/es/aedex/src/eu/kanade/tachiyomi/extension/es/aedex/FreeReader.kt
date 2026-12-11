package eu.kanade.tachiyomi.extension.es.aedex

import android.util.Base64
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.buffer
import java.io.IOException
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlin.random.Random

// The site's free reading mode: a countdown over a WebSocket whose challenges are signed with a per-chapter key
class FreeReader {
    private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()

    val publicKey: String = keyPair.public.encoded.base64Url()

    // The "ready" frame, or the site's "error"/"early_access" frame
    suspend fun countdown(client: OkHttpClient, headers: Headers, wsUrl: String, ticket: String): FreeReaderFrameDto = coroutineScope {
        // Like the site's client, only ws_url's host is kept
        val url = Request.Builder().url(wsUrl).build().url.newBuilder()
            .encodedPath("/ws/free-reader")
            .query(null)
            .addQueryParameter("ticket", ticket)
            .build()
        // Upgraded by hand: Mihon builds whose R8 made WebSocketListener's methods final can't load a listener
        val request = Request.Builder().url(url).headers(headers)
            .header("Connection", "Upgrade")
            .header("Upgrade", "websocket")
            .header("Sec-WebSocket-Version", "13")
            .header("Sec-WebSocket-Key", Random.nextBytes(16).base64())
            .build()
        val response = withContext(Dispatchers.IO) {
            client.newBuilder().protocols(listOf(Protocol.HTTP_1_1)).build().newCall(request).execute()
        }
        val socket = response.socket ?: response.use { throw IOException(Aedex.OPEN_FAILED) }
        val closer = launch {
            try {
                awaitCancellation()
            } finally {
                socket.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) { exchange(socket.source.buffer(), socket.sink.buffer()) }
        } finally {
            closer.cancel()
        }
    }

    private fun exchange(source: BufferedSource, sink: BufferedSink): FreeReaderFrameDto {
        while (true) {
            // Like the site's handler: unparseable and unknown frames are ignored
            val frame = try {
                source.readMessage(sink).parseAs<FreeReaderFrameDto>()
            } catch (_: SerializationException) {
                continue
            }
            when (frame.type) {
                "countdown" -> frame.challenge?.let {
                    sink.writeFrame(OP_TEXT, FreeReaderAckDto("ack", it, sign(it)).toJsonString().encodeUtf8())
                }
                "ready", "error", "early_access" -> {
                    sink.writeFrame(OP_CLOSE, Buffer().writeShort(1000).readByteString())
                    return frame
                }
            }
        }
    }

    // The next text message; pings are answered, a close frame ends the reader
    private fun BufferedSource.readMessage(sink: BufferedSink): String {
        val message = Buffer()
        while (true) {
            val head = readByte().toInt()
            val length = when (val size = readByte().toInt() and 0x7f) {
                126 -> readShort().toLong() and 0xffff
                127 -> readLong()
                else -> size.toLong()
            }
            val payload = readByteString(length)
            when (head and 0x0f) {
                OP_CONTINUATION, OP_TEXT -> {
                    message.write(payload)
                    if (head and 0x80 != 0) return message.readUtf8()
                }
                OP_PING -> sink.writeFrame(OP_PONG, payload)
                OP_CLOSE -> {
                    val code = if (payload.size >= 2) Buffer().write(payload).readShort().toInt() and 0xffff else 1005
                    throw IOException("El lector gratuito se cerró ($code); vuelve a intentarlo")
                }
            }
        }
    }

    // Client frames must be masked
    private fun BufferedSink.writeFrame(opcode: Int, payload: ByteString) {
        writeByte(0x80 or opcode)
        when {
            payload.size < 126 -> writeByte(0x80 or payload.size)
            payload.size <= 0xffff -> writeByte(0x80 or 126).writeShort(payload.size)
            else -> writeByte(0x80 or 127).writeLong(payload.size.toLong())
        }
        val mask = Random.nextBytes(4)
        write(mask)
        write(ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() })
        flush()
    }

    // ECDSA P-256 signature as WebCrypto gives it: raw r||s
    private fun sign(challenge: String): String {
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(keyPair.private)
            update(challenge.encodeToByteArray())
            sign()
        }
        val rLength = der[3].toInt()
        val r = BigInteger(der.copyOfRange(4, 4 + rLength))
        val s = BigInteger(der.copyOfRange(6 + rLength, der.size))
        return (r.toFixed() + s.toFixed()).base64Url()
    }

    private fun BigInteger.toFixed() = toByteArray().takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }

    private fun ByteArray.base64() = Base64.encodeToString(this, Base64.NO_WRAP)

    private fun ByteArray.base64Url() = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    companion object {
        private const val OP_CONTINUATION = 0x0
        private const val OP_TEXT = 0x1
        private const val OP_CLOSE = 0x8
        private const val OP_PING = 0x9
        private const val OP_PONG = 0xa
    }
}
