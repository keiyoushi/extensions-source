package eu.kanade.tachiyomi.extension.es.aedex

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import eu.kanade.tachiyomi.multisrc.catharsis.LiveRequest
import eu.kanade.tachiyomi.multisrc.catharsis.LiveTokenDto
import eu.kanade.tachiyomi.multisrc.catharsis.descramble
import eu.kanade.tachiyomi.multisrc.catharsis.tilePlan
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.parseAs
import keiyoushi.utils.readUShortBigEndian
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.xor
import keiyoushi.utils.xorInPlace
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock

// Pages of the free reader: signed requests, XOR-masked images, shuffled over an 8x8 grid when the page has a key
class ImageInterceptor(
    // A new visit to the reader for a chapter, given the seed of the stale one
    private val renewSession: (chapterKey: String, staleSeed: String) -> ReaderSession?,
) : Interceptor {

    private val liveTokens = ConcurrentHashMap<String, LiveToken>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment
        if (fragment == null || request.url.pathSegments.take(2) != listOf("lector", "p")) return chain.proceed(request)
        val parts = fragment.split(':', limit = 6)
        val keys = VisitKeys.parse(parts)
        val index = parts[4].toInt()
        val chapterKey = parts[5]

        val (response, visit) = proceedPage(chain, request, keys)?.let { it to keys } ?: run {
            // The site forgot the visit this URL came from, so take the page from a new one
            val session = renewSession(chapterKey, keys.seed)?.takeIf { index < it.pageCount } ?: throw IOException(VISIT_OUTDATED)
            val renewed = request.newBuilder()
                .url(session.imageUrl(index, chapterKey))
                .fetch(Fetch.XHR.from(session.readerUrl))
                .build()
            val page = proceedPage(chain, renewed, session.keys) ?: throw IOException(VISIT_OUTDATED)
            page to session.keys
        }
        if (!response.isSuccessful) return response

        // Newer pages carry their keys in a trailer, the headers are then a decoy
        val trailer = response.body.source().peek().readByteArray().pageTrailer(visit.token, response.request.url.pathSegments[2])
        val pageXorKey = trailer?.xorKey ?: response.header("X-Page-Xor")?.toIntOrNull()
        val scrambleKey = trailer?.key ?: response.header("X-Page-Key").orEmpty()
        // The reader spaces the shuffled strips apart by this many px
        val tileGutter = trailer?.gutter ?: response.header("X-Tile-Gutter")?.toIntOrNull() ?: 0

        // Plain, the page's XOR key, then 0x43 for older chapters, like the site's reader
        val header = response.body.source().peek().readByteArray(HEADER_SIZE)
        val xorKey = listOfNotNull(0, pageXorKey, LEGACY_XOR_KEY).firstOrNull { isImageHeader(header.xor(it)) }
        if (xorKey == null) {
            response.close()
            throw IOException("Formato de imagen desconocido; actualiza la extensión")
        }
        val plain = if (xorKey == 0) response else response.xor(xorKey)
        if (scrambleKey.isBlank()) return plain
        val image = plain.body.use { BitmapFactory.decodeStream(it.byteStream()) }
            ?: throw IOException("No se pudo decodificar la imagen")
        val result = descramble(image, tileGutter) { width, height -> tilePlan(mulberry32(scrambleKey.hashCode()), width, height) }
        image.recycle()

        val buffer = Buffer()
        result.compress(Bitmap.CompressFormat.WEBP, 90, buffer.outputStream())
        result.recycle()
        return response.newBuilder()
            .body(buffer.asResponseBody(MEDIA_TYPE, buffer.size))
            .build()
    }

    // Null on 409: the site no longer knows the visit
    private fun proceedPage(chain: Interceptor.Chain, request: Request, keys: VisitKeys): Response? {
        val signer = keys.signer
        val (proofName, proof) = signer.proof("p", request.url.pathSegments[2], keys.now())
        val liveToken = liveToken(chain, request, keys) ?: return null
        val response = chain.proceed(
            request.newBuilder()
                .url(request.url.newBuilder().fragment(null).build())
                .header(signer.buildName, signer.buildId)
                .header(proofName, proof)
                .header(signer.liveName, liveToken)
                .build(),
        )
        if (response.code == 409) {
            response.close()
            return null
        }
        return response
    }

    // The site's heartbeat: pages are only served along a live token, which it hands out for a while
    private fun liveToken(chain: Interceptor.Chain, request: Request, keys: VisitKeys): String? {
        fun cached() = liveTokens[keys.liveKey]?.takeIf { it.expiresAt > Clock.System.now().toEpochMilliseconds() }?.token
        cached()?.let { return it }
        synchronized(liveTokens) {
            cached()?.let { return it }
            val signer = keys.signer
            val (proofName, proof) = signer.proof("v", keys.liveKey, keys.now())
            val live = chain.proceed(
                request.newBuilder()
                    .url(request.url.newBuilder().encodedPath("/lector/${signer.livePath}/").query(null).fragment(null).build())
                    .post(LiveRequest(keys.liveKey).toJsonRequestBody())
                    .header(signer.buildName, signer.buildId)
                    .header(proofName, proof)
                    .build(),
            ).use { response ->
                if (response.code == 409) return null
                if (!response.isSuccessful) throw HttpException(response.code)
                response.parseAs<LiveTokenDto>()
            }
            // Renewed a little before it runs out
            val expiresAt = Clock.System.now().toEpochMilliseconds() + maxOf(MIN_LIVE_TTL, live.ttl - LIVE_MARGIN)
            liveTokens[keys.liveKey] = LiveToken(live.token, expiresAt)
            return live.token
        }
    }

    private fun VisitKeys.now() = Clock.System.now().toEpochMilliseconds() + clockOffset

    private class LiveToken(val token: String, val expiresAt: Long)

    companion object {
        private const val LEGACY_XOR_KEY = 0x43
        private const val VISIT_OUTDATED = "El lector del sitio cambió, vuelve a abrir el capítulo"
        private const val HEADER_SIZE = 12L
        private const val MIN_LIVE_TTL = 5_000L
        private const val LIVE_MARGIN = 5_000L
        private val MEDIA_TYPE = "image/webp".toMediaType()
    }
}

private class PageTrailer(val key: String, val xorKey: Int, val gutter: Int)

// Like the reader's extract_trailer: magic, XOR key, gutter, key length and key, masked with
// sha256("t:m0:handle") + sha256("t:m1:handle"), then its length in 2 bytes
private fun ByteArray.pageTrailer(token: String, handle: String): PageTrailer? {
    if (size < 2) return null
    val length = readUShortBigEndian(size - 2)
    val mask = "$token:m0:$handle".sha256() + "$token:m1:$handle".sha256()
    if (length !in TRAILER_MAGIC.size + 3..minOf(mask.size, size - 2)) return null
    val data = copyOfRange(size - 2 - length, size - 2).xorInPlace(mask)
    if (!data.copyOf(TRAILER_MAGIC.size).contentEquals(TRAILER_MAGIC)) return null
    val keyLength = data[6].toInt() and 0xFF
    if (7 + keyLength > length) return null
    return PageTrailer(data.copyOfRange(7, 7 + keyLength).decodeToString(), data[4].toInt() and 0xFF, data[5].toInt() and 0xFF)
}

private val TRAILER_MAGIC = byteArrayOf(0xAE.toByte(), 0xDE.toByte(), 0x58, 0x01)

// The reader's page shuffle generator
private fun mulberry32(seed: Int): () -> Double {
    var state = seed
    return {
        state += 0x6d2b79f5
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        (t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0
    }
}
