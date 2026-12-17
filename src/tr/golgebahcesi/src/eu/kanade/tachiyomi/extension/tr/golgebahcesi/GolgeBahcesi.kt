package eu.kanade.tachiyomi.extension.tr.golgebahcesi

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.aessiv.ChaCha20Poly1305
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import keiyoushi.utils.xor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.time.Instant

@Source
abstract class GolgeBahcesi : KeiSource() {
    override val altTitlesHeading = "Alternatif Adlar"

    private val apiBaseUrl get() = "https://api.${baseUrl.toHttpUrl().host}/api"

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.LATEST)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getSeries(slug).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiBaseUrl/series".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
            if (query.isNotEmpty()) addQueryParameter("search", query)

            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> addQueryParameter("sort", filter.toUriPart())
                    is StatusFilter -> filter.toUriPart()?.let { addQueryParameter("status", it) }
                    is TypeFilter -> filter.toUriPart()?.let { addQueryParameter("type", it) }
                    is GenreFilter -> filter.toUriPart()?.let { addQueryParameter("genre", it) }
                    is MinChaptersFilter -> filter.state.takeIf { it.isNotEmpty() }?.let { addQueryParameter("minChapters", it) }
                    else -> {}
                }
            }
        }.build()

        val result = client.get(url, Fetch.XHR).parseAs<SeriesListResponse>()
        val mangas = result.data.map { it.toSManga() }
        val hasNextPage = result.pagination.currentPage < result.pagination.totalPages
        return MangasPage(mangas, hasNextPage)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(
        "$apiBaseUrl/recommendations/series/${manga.url}/similar",
        Fetch.XHR,
    ).parseAs<Recommended>().recommendations.map { it.toSManga() }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getSeries(manga.url) else manga },
        chapters = {
            if (fetchChapters) {
                client.get("$apiBaseUrl/series/${manga.url}/chapters", Fetch.XHR).parseAs<List<ChapterDto>>().map { chapter ->
                    SChapter(
                        url = "/${chapter.id}/${chapter.seriesSlug}/${chapter.slug}",
                        name = chapter.title,
                        chapterNumber = chapter.number,
                        dateUpload = Instant.tryParse(chapter.releaseDate ?: chapter.createdAt),
                    )
                }
            } else {
                chapters
            }
        },
    )

    private suspend fun getSeries(slug: String) = client.get("$apiBaseUrl/series/$slug", Fetch.XHR).parseAs<SeriesDto>().toSManga()

    // Stored as /<id>/<series slug>/<chapter slug>
    private val SChapter.pathSegments get() = "$baseUrl$url".toHttpUrl().pathSegments

    override fun getChapterUrl(chapter: SChapter): String {
        val segments = chapter.pathSegments
        return "$baseUrl/manga/${segments[1]}/bolum/${segments[2]}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapter.pathSegments[0]
        val dto = client.get("$apiBaseUrl/chapters/$chapterId", Fetch.XHR).parseAs<ChapterDto>()
        if (dto.isLocked) return emptyList()
        return when (dto.deliverySystem) {
            null, "legacy" -> dto.pages.orEmpty().map { Page(it.index, imageUrl = it.url) }
            "secure" -> getSecurePages(dto, getChapterUrl(chapter))
            else -> throw Exception("Desteklenmeyen bölüm türü: ${dto.deliverySystem}")
        }
    }

    private val readerKey by lazy { ReaderKey() }

    private val preferences by getPreferencesLazy()

    private val phoneProfile: PhoneProfile
        get() {
            if (!preferences.contains(PROFILE_SEED_PREF)) {
                preferences.edit().putInt(PROFILE_SEED_PREF, Random.nextInt()).apply()
            }
            return PHONE_PROFILES[Random(preferences.getInt(PROFILE_SEED_PREF, 0)).nextInt(PHONE_PROFILES.size)]
        }

    private suspend fun getSecurePages(chapter: ChapterDto, chapterUrl: String): List<Page> {
        val number = chapter.number.toString().removeSuffix(".0")
        val body = getManifest("$apiBaseUrl/chapters/${chapter.seriesSlug}/chapter-$number/manifest".toHttpUrl(), chapterUrl)
            ?: return emptyList()
        val manifestKey = manifestKey(null)
        val manifest = body.toSecureManifestOrNull(manifestKey)
            ?: body.toSecureManifestOrNull(manifestKey(manifestKey))
            ?: throw Exception(UPDATE_MESSAGE)
        val key = try {
            manifest.pageKey()
        } catch (e: Exception) {
            throw Exception(UPDATE_MESSAGE, e)
        }
        val fragment = "$KEY_PREFIX${key.toBase64Url()}"
        return manifest.pages.map { page ->
            Page(page.index, imageUrl = page.url.toHttpUrl().newBuilder().fragment(fragment).build().toString())
        }
    }

    private fun JsonElement.toSecureManifestOrNull(manifestKey: ByteArray): SecureManifest? = try {
        val encrypted = parseAs<ManifestResponse>()
        if (encrypted.data == null || encrypted.nonce == null) {
            parseAs<SecureManifest>()
        } else {
            decryptManifest(manifestKey, encrypted.nonce.decodeBase64Url(), encrypted.data.decodeBase64Url()).decodeToString().parseAs<SecureManifest>()
        }
    } catch (_: SerializationException) {
        null
    }

    @Volatile
    private var cachedManifestKey: ByteArray? = null
    private val manifestKeyMutex = Mutex()

    private suspend fun manifestKey(stale: ByteArray?): ByteArray = manifestKeyMutex.withLock {
        cachedManifestKey?.takeIf { it !== stale }?.let { return it }
        val wasm = client.get("$baseUrl/_kalinka", Fetch.XHR, CacheControl.FORCE_NETWORK).body.bytes()
        readManifestKey(wasm).also { cachedManifestKey = it }
    }

    private fun SecureManifest.pageKey(): ByteArray {
        val key = when {
            contentKey != null -> contentKey.decodeBase64Url()
            serverKey != null && wrappedKey != null && wrapIv != null -> readerKey.contentKey(serverKey, wrappedKey, wrapIv)
            else -> throw Exception("Bölüm anahtarı bulunamadı")
        }
        return if (integrityCoupled) key.xor(INTEGRITY_KEY) else key
    }

    private suspend fun getManifest(url: HttpUrl, chapterUrl: String): JsonElement? {
        var reminted = false
        var challenged = false
        while (true) {
            val token = deviceToken()
            val challenges = challengeCount.get()
            val response = client.get(url, readerHeaders(token), Fetch.XHR, CacheControl.FORCE_NETWORK, ensureSuccess = false)
            val code = response.code
            val body = try {
                response.parseAs<JsonElement>()
            } catch (_: SerializationException) {
                throw Exception("Bölüm yüklenemedi (HTTP $code), WebView'de açmayı deneyin")
            }
            if (code == 200) return body
            val result = body.parseAs<ManifestResponse>()
            when {
                result.code in REMINT_CODES && !reminted -> {
                    reminted = true
                    mintDeviceToken(token)
                }
                result.challenge && !challenged -> {
                    challenged = true
                    passChallenge(result, chapterUrl, challenges)
                }
                result.code == "ADULT_LOGIN_REQUIRED" -> throw Exception("Bu bölümü okumak için WebView üzerinden giriş yapın")
                result.code == "CHAPTER_LOCKED" || result.gate != null -> return null
                else -> throw Exception(result.error ?: "Bölüm yüklenemedi (HTTP $code)")
            }
        }
    }

    private fun readerHeaders(token: String?) = headersBuilder()
        .set("X-Client-Check", CLIENT_CHECK)
        .set("X-Reader-Pub", readerKey.encoded)
        .apply { token?.let { set("X-Devid-Mirror", it) } }
        .build()

    private val apiHttpUrl get() = apiBaseUrl.toHttpUrl()

    private fun storedToken() = client.cookieJar.loadForRequest(apiHttpUrl).firstOrNull { it.name == TOKEN_COOKIE }?.value

    private val tokenMutex = Mutex()

    private suspend fun deviceToken() = storedToken() ?: mintDeviceToken(null)

    private suspend fun mintDeviceToken(stale: String?): String? = tokenMutex.withLock {
        storedToken()?.takeIf { it != stale }?.let { return it }
        val nonce = client.get("$apiBaseUrl/devid/nonce", Fetch.XHR, CacheControl.FORCE_NETWORK).parseAs<DevidNonce>()
        if (nonce.off) return null
        if (nonce.bits > 40) throw Exception("Cihaz doğrulaması yapılamadı")
        val request = IdentifyRequest(nonce.nonce, solveProof(nonce.nonce, nonce.bits), deviceSignals(nonce.nonce, headers["User-Agent"]!!, phoneProfile))
        client.post("$apiBaseUrl/devid/identify", Fetch.XHR, request.toJsonRequestBody()).close()
        storedToken()
    }

    private val challengeMutex = Mutex()
    private val challengeCount = AtomicInteger()

    private suspend fun passChallenge(challenge: ManifestResponse, chapterUrl: String, seen: Int) = challengeMutex.withLock {
        if (challengeCount.get() != seen) return@withLock
        if (challenge.provider != "turnstile" || challenge.sitekey == null) {
            throw Exception("Desteklenmeyen doğrulama türü: ${challenge.provider}")
        }
        val token = getTurnstileToken(chapterUrl, challenge.sitekey)
        client.post(
            "$apiBaseUrl/chapters/challenge".toHttpUrl(),
            readerHeaders(storedToken()),
            Fetch.XHR,
            ChallengeRequest(token, challenge.provider).toJsonRequestBody(),
        ).close()
        challengeCount.incrementAndGet()
    }

    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("Accept-Language", "tr-TR,tr;q=0.9")

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        val key = request.url.fragment?.takeIf { it.startsWith(KEY_PREFIX) }?.removePrefix(KEY_PREFIX)
            ?: return@addInterceptor chain.proceed(request)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return@addInterceptor response
        val data = response.body.bytes()
        val image = try {
            ChaCha20Poly1305.decrypt(key.decodeBase64Url(), data.copyOfRange(0, 12), data.copyOfRange(12, data.size), ByteArray(0))
        } catch (e: Exception) {
            throw IOException("Sayfa çözülemedi", e)
        }
        response.newBuilder()
            .body(image.toResponseBody())
            .build()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$apiBaseUrl/genres", Fetch.XHR)
        .parseAs<List<Genre>>()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOf(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
            MinChaptersFilter(),
        ) + listOfNotNull(
            data?.parseAs<List<Genre>>()?.map { it.name to it.slug }
                ?.takeIf { it.isNotEmpty() }
                ?.let(::GenreFilter),
        ),
    )

    companion object {
        private const val CLIENT_CHECK = "eyJib3RkIjpmYWxzZSwiZXZ0IjpmYWxzZSwidiI6MX0="
        private const val TOKEN_COOKIE = "gb_ctx"
        private const val KEY_PREFIX = "key="
        private const val UPDATE_MESSAGE = "Bölüm çözülemedi, eklentiyi güncelleyin"
        private const val PROFILE_SEED_PREF = "phone_profile_seed"
        private val REMINT_CODES = setOf("READER_ID_REQUIRED", "SESSION_BURNED", "FINGERPRINT_BANNED")
    }
}
