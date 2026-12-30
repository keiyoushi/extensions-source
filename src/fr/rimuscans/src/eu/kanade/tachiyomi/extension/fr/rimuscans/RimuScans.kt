package eu.kanade.tachiyomi.extension.fr.rimuscans

import android.content.SharedPreferences
import androidx.preference.CheckBoxPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.aesCtr
import keiyoushi.utils.aesGcm
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document
import kotlin.io.encoding.Base64
import kotlin.time.Instant

@Source
abstract class RimuScans :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    // Images under /uploads/ aren't counted.
    override fun OkHttpClient.Builder.configureClient() = rateLimit(RATE_LIMIT) {
        it.host == baseUrl.toHttpUrl().host && !it.encodedPath.startsWith("/uploads/")
    }.addInterceptor(::decryptImage)

    override suspend fun getPopularMangaList(page: Int): MangasPage = seriesParse("$baseUrl/api/series?sort=popular&page=$page".toHttpUrl())

    // The home API's "updated" sort is bumped by views, so sort by the newest chapter's date instead.
    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val entries = client.get("$baseUrl/api/accueil", Fetch.XHR).parseAs<HomeDto>().sorties
        return MangasPage(entries.sortedByDescending { it.lastRelease }.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("search", query)
            } else {
                filters.forEach { filter ->
                    when (filter) {
                        is SortFilter -> filter.toUriPart().takeIf { it.isNotEmpty() && it != "updated" }
                            ?.let { addQueryParameter("sort", it) }
                        is TypeFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }
                            ?.let { addQueryParameter("types", it) }
                        is StatusFilter ->
                            filter.state
                                .filterIsInstance<StatusCheckBox>()
                                .filter { it.state }
                                .joinToString(",") { it.value }
                                .takeIf { it.isNotEmpty() }
                                ?.let { addQueryParameter("status", it) }
                        is MinChaptersFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }
                            ?.let { addQueryParameter("min_chapters", it) }
                        is PremiumOnlyFilter -> if (filter.state) addQueryParameter("premium", "1")
                        is GenreFilter ->
                            filter.state
                                .filter { it.state }
                                .joinToString(",") { it.name }
                                .takeIf { it.isNotEmpty() }
                                ?.let { addQueryParameter("genres", it) }
                        else -> {}
                    }
                }
            }
            addQueryParameter("page", page.toString())
        }.build()
        return seriesParse(url)
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/admin/genres", Fetch.XHR).parseAs<GenresDto>().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getRimuFilterList(data?.parseAs<GenresDto>()?.genres)

    private suspend fun seriesParse(url: HttpUrl): MangasPage {
        val dto = client.get(url, Fetch.XHR).parseAs<SeriesListDto>()
        return MangasPage(dto.series.map { it.toSManga(baseUrl) }, dto.hasMore)
    }

    // Lets the user paste a /manga/<slug> or /read/<slug>/<n> link (deeplinks map here too).
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val at = segments.indexOfFirst { it == "manga" || it == "read" }
        val slug = segments.getOrNull(at + 1)?.takeIf { at >= 0 && it.isNotEmpty() } ?: return null
        return mangaDetailsParse(client.get("$baseUrl/manga/$slug", Fetch.DOCUMENT).asJsoup()).apply { initialized = true }
    }

    // Details, chapters and pages live in the Next.js (App Router) server payload embedded in the pages.

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = mangaDetailsParse(document)
        // The page carries the series' current slug, so a renamed series still gets the right chapter urls.
        val slug = details.url.substringAfterLast("/")
        return SMangaUpdate(details, chapterListParse(document, slug))
    }

    private fun mangaDetailsParse(document: Document): SManga {
        val wrapper = document.extractNextJs<SerieWrapperDto>(
            predicate = { element -> element is JsonObject && (element["serie"] as? JsonObject)?.containsKey("isAdult") == true },
        ) ?: throw Exception("Détails introuvables")

        val note = document.extractNextJs<NoteDto>(
            predicate = { element -> element is JsonObject && "moyenne" in element && "nombre" in element },
        )

        return wrapper.toSManga(baseUrl, note)
    }

    private fun chapterListParse(document: Document, slug: String): List<SChapter> {
        val showPremium = preferences.getBoolean(SHOW_PREMIUM_KEY, SHOW_PREMIUM_DEFAULT)

        return collectChapters(document)
            // The same chapter can appear in two arrays; if any copy is in early access, the chapter is locked.
            .groupBy { it.numero }
            .map { (_, copies) ->
                val access = when {
                    copies.none { it.avance } -> SChapter.ContentAccess.Open
                    else -> copies.firstNotNullOfOrNull { it.gratuitLe }
                        ?.let { SChapter.ContentAccess.Scheduled(Instant.fromEpochMilliseconds(it)) }
                        ?: SChapter.ContentAccess.Locked
                }
                copies.first() to access
            }
            .filter { (_, access) -> showPremium || access == SChapter.ContentAccess.Open }
            .sortedByDescending { it.first.numero }
            .map { (chapter, access) -> chapter.toSChapter(slug, SCANLATOR, baseUrl, access) }
    }

    /**
     * Collects every chapter object found in the page's Next.js flight data. Walks the whole payload tree
     * (the predicate always returns `false`) collecting each matching object.
     *
     * The payload deduplicates chapters across components: the full list holds some chapters only as string
     * references into a shorter "recent" array. Collecting at the object level, after the lib resolves those
     * references, recovers every chapter regardless of which array materialises it.
     */
    private fun collectChapters(document: Document): List<NextChapterDto> {
        val chapters = mutableListOf<NextChapterDto>()
        document.extractNextJs<JsonElement>(
            predicate = { element ->
                if (element is JsonObject && "numero" in element && "date" in element) {
                    chapters += element.parseAs<NextChapterDto>()
                }
                false
            },
        )
        return chapters
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Subscribers can read locked chapters, so the page is always requested.
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
            .extractNextJs<ReaderDto>(
                predicate = { element -> element is JsonObject && "total" in element && "depart" in element },
            ) ?: return emptyList()

        val token = reader.humain?.let {
            getTurnstileToken(baseUrl, siteKey = it.cle, action = TURNSTILE_ACTION, cData = it.sujet)
        }

        return collectPages(reader, token).mapIndexed { index, (url, key) ->
            Page(index, imageUrl = url.toAbsoluteUrl(baseUrl) + if (key != null) "#$key" else "")
        }
    }

    private suspend fun collectPages(reader: ReaderDto, token: String?): List<Pair<String, String?>> {
        val pages = mutableListOf<Pair<String, String?>>()
        var billet: String? = reader.depart.billet
        var cipher: String? = reader.depart.lot
        var humainToken = token

        while (pages.size < reader.total && !billet.isNullOrEmpty()) {
            val batch = cipher ?: fetchBatch(billet, humainToken).also { humainToken = null }
            cipher = null
            val (newPages, next) = decryptBatch(batch, billet)
            pages += newPages
            billet = next
        }
        return pages
    }

    private suspend fun fetchBatch(billet: String, token: String?): String = client.post("$baseUrl/api/lecture", Fetch.XHR, LectureRequestDto(billet, w = false, n = true, c = token).toJsonRequestBody())
        .parseAs<LectureResponseDto>().l

    private fun decryptBatch(batch: String, billet: String): Pair<List<Pair<String, String?>>, String?> {
        val raw = batch.base64UrlDecode()
        val plaintext = aesGcm(billet.sha256(), raw.copyOfRange(0, GCM_IV_SIZE))
            .doFinal(raw.copyOfRange(GCM_IV_SIZE, raw.size))
            .decodeToString()

        val parts = plaintext.parseAs<List<JsonElement>>()
        val next = parts.getOrNull(1)?.parseAs<String?>()
        val pages = parts[0].parseAs<List<List<String?>>>().map { it[0]!! to it.getOrNull(1) }
        return pages to next
    }

    private fun decryptImage(chain: Interceptor.Chain): Response {
        val key = chain.request().url.fragment?.takeIf { it.isNotEmpty() }
        val response = chain.proceed(chain.request())
        if (key == null || response.code != 200) return response

        val keyBytes = key.base64UrlDecode()
        val body = response.body
        val contentType = body.contentType()
        val image = aesCtr(keyBytes.copyOfRange(0, CTR_KEY_SIZE), keyBytes.copyOfRange(CTR_KEY_SIZE, keyBytes.size))
            .doFinal(body.bytes())
        return response.newBuilder().body(image.toResponseBody(contentType)).build()
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".fi-suites a.se-affiche[href*=/manga/]")
        .mapNotNull { element ->
            val href = element.attrOrNull("href") ?: return@mapNotNull null
            val title = element.selectFirst("strong")?.textOrNull() ?: return@mapNotNull null
            // The card image is served resized through /_next/image; its "url" param is the original cover.
            val cover = element.selectFirst("img")?.attrOrNull("abs:src")
                ?.toHttpUrlOrNull()?.queryParameter("url")
                ?.toAbsoluteUrl(baseUrl)
            SManga(url = href, title = title, thumbnailUrl = cover)
        }

    private fun String.base64UrlDecode(): ByteArray = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(this)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        CheckBoxPreference(screen.context).apply {
            key = SHOW_PREMIUM_KEY
            title = "Afficher les chapitres premium"
            summary = "Afficher les chapitres payants dans la liste."
            setDefaultValue(SHOW_PREMIUM_DEFAULT)
        }.also(screen::addPreference)
    }

    companion object {
        private const val SHOW_PREMIUM_KEY = "show_premium_chapters"
        private const val SHOW_PREMIUM_DEFAULT = false
        private const val SCANLATOR = "Devil Scan"
        private const val TURNSTILE_ACTION = "lecture"
        private const val RATE_LIMIT = 3
        private const val GCM_IV_SIZE = 12
        private const val CTR_KEY_SIZE = 16
    }
}
