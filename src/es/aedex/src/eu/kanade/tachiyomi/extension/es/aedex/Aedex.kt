package eu.kanade.tachiyomi.extension.es.aedex

import android.util.LruCache
import eu.kanade.tachiyomi.multisrc.catharsis.Catharsis
import eu.kanade.tachiyomi.multisrc.catharsis.ChapterDto
import eu.kanade.tachiyomi.multisrc.catharsis.MangaDto
import eu.kanade.tachiyomi.multisrc.catharsis.READER_CHANGED
import eu.kanade.tachiyomi.multisrc.catharsis.ReaderPassRequest
import eu.kanade.tachiyomi.multisrc.catharsis.ReaderSigner
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getString
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Source
abstract class Aedex : Catharsis() {

    override val apiUrl get() = "$baseUrl/api/backend"

    override val apiHeaders get() = headersBuilder()
        .set("System", "aedex")
        .set("X-FK-Sistema", "1")
        .build()

    override val mangaPath = "comic"

    override fun mangaKey(manga: MangaDto) = manga.slug

    override fun OkHttpClient.Builder.addReaderInterceptors(): OkHttpClient.Builder = addInterceptor(ImageInterceptor(::renewSession))

    // The site's pages open by uuid only. The API still lists series by slug, which stays the stored key: the uuid goes in memo
    override fun getMangaUrl(manga: SManga) = "$baseUrl/$mangaPath/${manga.memo.getStringOrNull(MEMO_UUID) ?: manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val series = chapter.memo.getStringOrNull(MEMO_UUID) ?: chapter.url.substringBeforeLast('/')
        return "$baseUrl/$mangaPath/$series/${chapter.url.substringAfterLast('/')}"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val uuid = manga.memo.getStringOrNull(MEMO_UUID) ?: seriesUuid(manga.url)
        val update = super.getMangaUpdate(SManga(url = uuid, title = manga.title), chapters, fetchDetails, fetchChapters)
        // An entry keeps the key it was stored under, its uuid when an older version opened it from a link
        return SMangaUpdate(
            manga = {
                update.manga().apply {
                    url = manga.url
                    memo = uuidMemo(uuid)
                }
            },
            chapters = {
                update.chapters().onEach {
                    it.url = "${manga.url}/${it.url.substringAfterLast('/')}"
                    it.memo = uuidMemo(uuid)
                }
            },
        )
    }

    // The site's own search finds a series by its slug, not by a uuid
    private suspend fun seriesUuid(key: String): String {
        val url = "$apiUrl/mangas".toHttpUrl().newBuilder().addQueryParameter("name", key).build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<SeriesListDto>().data.firstOrNull { it.slug == key }?.uuid ?: key
    }

    private fun uuidMemo(uuid: String) = buildJsonObject { put(MEMO_UUID, uuid) }

    // The series page, as the site renders it, with its slug and its unpacked chapters where the theme reads them
    override suspend fun seriesDetails(key: String): JsonElement {
        val series = client.get("$baseUrl/$mangaPath/$key", Fetch.DOCUMENT).asJsoup()
            .extractNextJs<SeriesPageDto> { it is JsonObject && (it["info"] as? JsonObject)?.getStringOrNull("slug") == key && it["packedChapters"] is JsonPrimitive }
            ?: throw Exception("No se encontraron los capítulos de la serie; actualiza la extensión")
        val chapters = unpackChapters(series.packedChapters, "${series.info.getString("id")}~$key")
        return JsonObject(series.info + mapOf("slug" to series.info.getValue("friendly_slug"), "capitulos" to chapters))
    }

    // The site XORs the chapter list with a xorshift stream seeded by the FNV-1a hash of "<id>~<uuid>"
    private fun unpackChapters(packed: String, seed: String): JsonArray {
        val bytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(packed)
        var state = FNV_OFFSET
        for (char in seed) {
            state = (state xor char.code) * FNV_PRIME
        }
        if (state == 0) state = XORSHIFT_FALLBACK_SEED
        for (i in bytes.indices) {
            state = state xor (state shl 13)
            state = state xor (state ushr 17)
            state = state xor (state shl 5)
            bytes[i] = (bytes[i].toInt() xor (state ushr 8)).toByte()
        }
        return bytes.decodeToString().parseAs()
    }

    // fecha_publicacion has no offset; the site shows date_created
    override fun chapterDate(chapter: ChapterDto) = Instant.tryParse(chapter.dateCreated)

    // Signs the site's reader calls; its keys come with the chapter page
    @Volatile
    private var signer: ReaderSigner? = null

    private val readerPassMutex = Mutex()
    private var currentReaderPass: Cookie? = null

    // Reader pass from the site's Cap proof-of-work; null when the site refused the redeem
    private suspend fun readerPass(fetch: Fetch, renew: Boolean): Cookie? = readerPassMutex.withLock {
        if (!renew) {
            (currentReaderPass ?: storedReaderPass())
                ?.takeIf { Instant.fromEpochMilliseconds(it.expiresAt) > Clock.System.now() + 1.minutes }
                ?.let { return@withLock it.also { currentReaderPass = it } }
        }
        val system = client.get("$apiUrl/system", apiHeaders, fetch).parseAs<SystemDto>()
        val capUrl = system.capApiEndpoint.toHttpUrl()
        val challenge = client.post(capUrl.resolve("challenge")!!, Fetch.XHR, RequestBody.EMPTY).parseAs<CapChallengeResponse>()
        val redeemed = client.post(
            capUrl.resolve("redeem")!!,
            Fetch.XHR,
            CapRedeemRequest(challenge.token, solveCap(challenge.token, challenge.challenge)).toJsonRequestBody(),
        ).parseAs<CapRedeemResponse>()
        val capToken = redeemed.token?.takeIf { redeemed.success }
            ?: throw Exception("No se pudo verificar el lector; vuelve a intentarlo")
        redeemReaderPass(capToken, system.capSitekey, fetch)?.also { currentReaderPass = it }
    }

    // The reader pass is the site's `ax_rp` cookie, bound to the connection's IP
    private fun storedReaderPass(): Cookie? = client.cookieJar.loadForRequest("$baseUrl/lector/".toHttpUrl())
        .firstOrNull { it.name == PASS_COOKIE }

    // 409: the site rotated its reader keys, the chapter page has the new ones
    private suspend fun redeemReaderPass(capToken: String, sitekey: String, fetch: Fetch): Cookie? {
        val signer = signer ?: throw IOException(READER_CHANGED)
        val passHeaders = headersBuilder().set(signer.buildName, signer.buildId).build()
        client.post(
            "$baseUrl/lector/pase",
            passHeaders,
            fetch,
            ReaderPassRequest(capToken, sitekey).toJsonRequestBody(),
            ensureSuccess = false,
        ).use { response ->
            if (response.code == 409) return null
            if (!response.isSuccessful) throw response.siteError(response.apiError()?.code)
        }
        return storedReaderPass() ?: throw IOException("El sitio no entregó el pase de lectura; vuelve a intentarlo en unos minutos")
    }

    private suspend fun requestFreeReader(chapter: SChapter, fetch: Fetch, freeReader: FreeReader): FreeReaderDto {
        val slug = chapter.memo.getString(MEMO_UUID)
        // The site sends the number as parseFloat does
        val number = chapter.url.substringAfterLast('/').let { it.toDoubleOrNull()?.toString()?.removeSuffix(".0") ?: it }
        val body = FreeReaderRequest(slug, number, "gratis").toJsonRequestBody()
        var renewPass = false
        for (attempt in 1..MAX_ATTEMPTS) {
            val retry = attempt < MAX_ATTEMPTS
            val readerSigner = signer ?: loadSigner(chapter).also { signer = it }
            if (readerPass(fetch, renewPass) == null) {
                if (!retry) throw IOException("El lector del sitio cambió, vuelve a intentarlo")
                signer = null
                continue
            }
            val time = Clock.System.now().toEpochMilliseconds()
            val (proofName, proof) = readerSigner.proof("c", "$slug/$number", time)
            val readerHeaders = headersBuilder()
                .set("X-Catharsis-Ws-Pub", freeReader.publicKey)
                .set(readerSigner.buildName, readerSigner.buildId)
                .set(proofName, proof)
                .build()
            client.post("$baseUrl/lector/capitulo", readerHeaders, fetch, body, ensureSuccess = false).use { response ->
                when {
                    response.isSuccessful -> return response.parseAs<FreeReaderDto>()
                    response.code == 409 && retry -> signer = null
                    else -> {
                        val code = response.apiError()?.code
                        when {
                            // The pass is gone, or was given to another IP: solve a new one
                            response.code == 403 && code == "READER_PASS_REQUIRED" && retry -> renewPass = true
                            code == "LOGIN_REQUIRED" -> loginRequired()
                            else -> throw response.siteError(code)
                        }
                    }
                }
            }
        }
        throw IOException(OPEN_FAILED)
    }

    private suspend fun loadSigner(chapter: SChapter): ReaderSigner {
        val doc = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        doc.selectFirst("[data-t][data-s]")?.let { vault ->
            return ReaderSigner("ax", vault.attr("data-t"), vault.attr("data-s"))
        }
        val hexAttrs = doc.select("[hidden]").firstNotNullOfOrNull { el ->
            el.attributes()
                .filter { it.key.startsWith("data-") && HEX_32_REGEX.matches(it.value) }
                .takeIf { it.size == 2 }
        } ?: throw IOException(READER_CHANGED)
        return ReaderSigner("ax", hexAttrs[0].value, hexAttrs[1].value)
    }

    private suspend fun openReader(chapter: SChapter): Document {
        // Chapters stored by older versions, and renewed visits, only have the key
        if (MEMO_UUID !in chapter.memo) chapter.memo = uuidMemo(seriesUuid(chapter.url.substringBeforeLast('/')))
        val fetch = Fetch.XHR.from("${getChapterUrl(chapter)}?modo=gratis")
        val freeReader = FreeReader()
        val free = requestFreeReader(chapter, fetch, freeReader)
        // WebSockets stay on OkHttp: Cronet can't upgrade a connection
        val wsHeaders = headersBuilder().set("Origin", baseUrl).build()
        val ready = freeReader.countdown(network.client, wsHeaders, free.wsUrl, free.wsTicket)
        if (ready.type != "ready") {
            val code = if (ready.type == "early_access") "EARLY_ACCESS" else ready.code
            if (code == "LOGIN_REQUIRED") loginRequired()
            throw IOException(siteMessage(code) ?: ready.message ?: OPEN_FAILED)
        }
        return client.post(
            ready.redirectUrl!!,
            Fetch.DOCUMENT.from(getChapterUrl(chapter)),
            FormBody.Builder().add("data", ready.redirectData!!).build(),
        ).asJsoup()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val session = readerSession(openReader(chapter))
        sessions.put(chapter.url, session)
        return List(session.pageCount) { index ->
            Page(index, url = session.readerUrl, imageUrl = session.imageUrl(index, chapter.url))
        }
    }

    private fun readerSession(reader: Document): ReaderSession {
        // Same lookups as the site's own reader script
        val seed = reader.selectFirst("meta[name=reader-token]")?.attr("content")
            ?: reader.getElementById("bv-frame")?.attr("data-seed")
            ?: throw IOException(READER_CHANGED)
        val lector = reader.select("script").firstNotNullOfOrNull { LECTOR_REGEX.find(it.data())?.groupValues?.get(1) }
            ?.let { Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(it).decodeToString().parseAs<LectorDto>() }
            ?: throw IOException(READER_CHANGED)
        val handles = lector.pages.ifEmpty {
            reader.select("canvas.manga-page-canvas").mapNotNull { it.attrOrNull("data-cid") ?: it.attrOrNull("data-h") }
        }.ifEmpty { throw IOException("No se encontraron las páginas; abre el capítulo en WebView") }
        return ReaderSession(
            readerUrl = reader.location(),
            keys = VisitKeys(lector.token, seed, lector.liveKey, lector.now - Clock.System.now().toEpochMilliseconds()),
            handles = handles,
        )
    }

    private val sessions = LruCache<String, ReaderSession>(10)
    private val sessionLock = Mutex()

    // The page list Mihon caches can hold the keys of a visit the site forgot:
    // a new visit replaces it, unless another page request already made one
    private fun renewSession(chapterKey: String, staleSeed: String): ReaderSession? = runBlocking {
        sessionLock.withLock {
            sessions[chapterKey]?.takeIf { it.keys.seed != staleSeed }
                ?: readerSession(openReader(SChapter.create().apply { url = chapterKey })).also { sessions.put(chapterKey, it) }
        }
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .fetch(Fetch.XHR.from(page.url))
        .build()

    companion object {
        private const val MEMO_UUID = "uuid"
        private const val PASS_COOKIE = "ax_rp"
        private const val FNV_OFFSET = 0x811c9dc5.toInt()
        private const val FNV_PRIME = 0x01000193
        private const val XORSHIFT_FALLBACK_SEED = 0x9e3779b9.toInt()
        private const val MAX_ATTEMPTS = 3
        internal const val OPEN_FAILED = "No se pudo abrir el lector; vuelve a intentarlo"
        private val HEX_32_REGEX = Regex("^[0-9a-f]{32}$")
        private val LECTOR_REGEX = Regex("""window\.(?:readerContext|__BV_CTX__)\s*=\s*JSON\.parse\(atob\("([^"]+)"\)\)""")
    }
}
