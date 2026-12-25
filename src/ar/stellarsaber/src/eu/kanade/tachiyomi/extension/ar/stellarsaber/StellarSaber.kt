package eu.kanade.tachiyomi.extension.ar.stellarsaber

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.aesGcm
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@Source
abstract class StellarSaber : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::imageInterceptor)

    private fun listingUrl(page: Int, sort: String): HttpUrl = baseUrl.toHttpUrl().newBuilder().apply {
        addPathSegment("manga")
        if (page > 1) addPathSegments("page/$page")
        addPathSegment("")
        addQueryParameter("sort", sort)
    }.build()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val response = client.get(listingUrl(page, "rating"), Fetch.DOCUMENT)

        return parseMangaListPage(response.asJsoup())
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val response = client.get(listingUrl(page, "latest"), Fetch.DOCUMENT)

        return parseMangaListPage(response.asJsoup())
    }

    private fun parseMangaListPage(document: Document): MangasPage {
        val entries = document.select(".card-grid .card").map { element ->
            SManga.create().apply {
                setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
                title = element.selectFirst(".card__title")!!.text()
                thumbnailUrl = element.selectFirst("img")?.imageUrl()
            }
        }

        val hasNextPage = document.selectFirst(".nav-links .next") != null

        return MangasPage(entries, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.size < 2 || url.pathSegments[0] != "manga") return null

        val path = "/manga/${url.pathSegments[1]}/"
        val document = client.get(baseUrl + path, Fetch.DOCUMENT).asJsoup()

        return parseMangaDetails(document, path).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val data = searchWithNonce(page, query).parseAs<SearchResponse>()

        val entries = data.data.results.map { result ->
            SManga.create().apply {
                setUrlWithoutDomain(result.url)
                title = Parser.unescapeEntities(result.title, false)
                thumbnailUrl = result.cover
            }
        }

        return MangasPage(entries, page < data.data.maxPages)
    }

    private suspend fun searchWithNonce(page: Int, query: String): Response {
        val response = search(page, query, nonce ?: refreshNonce(), ensureSuccess = false)
        if (response.code != 403) return response
        response.close()
        return search(page, query, refreshNonce(), ensureSuccess = true)
    }

    private suspend fun search(page: Int, query: String, nonce: String, ensureSuccess: Boolean): Response {
        val body = MultipartBody.Builder().apply {
            setType(MultipartBody.FORM)
            addFormDataPart("action", "flavor_ajax_filter_content")
            addFormDataPart("nonce", nonce)
            addFormDataPart("page", page.toString())
            addFormDataPart("keyword", query)
            addFormDataPart("type", "manga")
        }.build()

        return client.post("$baseUrl/wp-admin/admin-ajax.php", Fetch.XHR, body, ensureSuccess)
    }

    @Volatile
    private var nonce: String? = null

    private suspend fun refreshNonce(): String {
        val document = client.get("$baseUrl/manga/", Fetch.DOCUMENT).asJsoup()
        val script = document.selectFirst("#flavor-ajax-js-extra")!!.data()
        return script.extract(AJAX_NONCE_REGEX).also { nonce = it }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(parseMangaDetails(document, manga.url), parseChapterList(document))
    }

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val element = document.selectFirst(".detail-content")!!
        val meta = element.select(".detail-meta__label").associate { label ->
            label.text() to label.nextElementSibling()?.text()
        }
        val type = meta["النوع"]
        val genres = element.select(".detail-info > .detail-genres a").map { it.text() }

        return SManga(
            url = url,
            title = element.selectFirst(".detail-info__title")!!.text(),
            thumbnailUrl = element.selectFirst(".detail-poster img")?.imageUrl(),
            author = meta["المؤلف"],
            artist = meta["الرسّام"],
            status = parseStatus(meta["الحالة"]),
            genres = (listOfNotNull(type) + genres),
            altTitles = element.selectFirst(".detail-info__alt-title")?.text()?.split(", ").orEmpty(),
            rating = SManga.Rating.of(element.selectFirst(".detail-rating__score")?.text()?.toDoubleOrNull(), max = 10),
            extraInfo = listOf(SManga.ExtraInfo("سنة الإصدار", meta["سنة الإصدار"])),
            description = MarkdownDescription.Builder()
                .description(element.selectFirst("#detail-desc"))
                .build(),
        )
    }

    private fun parseStatus(status: String?): SManga.Status = when {
        status == null -> SManga.Status.UNKNOWN
        "مستمر" in status -> SManga.Status.ONGOING
        "مكتمل" in status -> SManga.Status.COMPLETED
        "ملغا" in status -> SManga.Status.CANCELLED
        "متوقف" in status -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select(".volume-group").flatMap { volume ->
        val volumeName = volume.selectFirst(".volume-group__label")?.text()

        volume.select(".chapter-item").map { element ->
            val title = element.selectFirst(".chapter-item__title")!!.text()
            val numberText = element.selectFirst(".chapter-item__number")?.text()

            SChapter.create().apply {
                setUrlWithoutDomain(element.absUrl("href"))
                name = buildString {
                    if (!volumeName.isNullOrEmpty()) {
                        append("$volumeName - ")
                    }
                    if (!numberText.isNullOrEmpty() && numberText !in title) {
                        append("$numberText: ")
                    }
                    append(title)
                }
                numberText?.let { NUMBER_REGEX.find(it) }?.let { number = it.value.toDouble() }
                scanlators = listOfNotNull(element.selectFirst(".chapter-item__team")?.text())
                dateUpload = parseRelativeDate(element.selectFirst(".chapter-item__date")?.text())
            }
        }
    }

    private fun parseRelativeDate(date: String?): Long {
        date ?: return 0L
        val number = NUMBER_REGEX.find(date)?.value?.toIntOrNull()

        val duration: Duration = if (number == null) {
            when {
                date.contains("دقيقتين") -> 2.minutes
                date.contains("دقيقة") -> 1.minutes
                date.contains("ساعتين") -> 2.hours
                date.contains("ساعة") -> 1.hours
                date.contains("يومين") -> 2.days
                date.contains("يوم") -> 1.days
                date.contains("أسبوعين") -> 14.days
                date.contains("أسبوع") -> 7.days
                date.contains("شهرين") -> 60.days
                date.contains("شهر") -> 30.days
                date.contains("سنتين") -> 730.days
                date.contains("سنة") -> 365.days
                else -> return 0L
            }
        } else {
            when {
                date.contains("دقيقة") || date.contains("دقائق") -> number.minutes
                date.contains("ساعة") || date.contains("ساعات") -> number.hours
                date.contains("يوم") || date.contains("أيام") -> number.days
                date.contains("أسبوع") || date.contains("أسابيع") -> (number * 7).days
                date.contains("شهر") || date.contains("أشهر") -> (number * 30).days
                date.contains("سنة") || date.contains("سنوات") -> (number * 365).days
                else -> return 0L
            }
        }

        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()

        val key = fetchCdnKey(document, chapterUrl)

        return document.select("img.reader__page[data-cdn-url]")
            .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("data-cdn-url") + "#$key") }
    }

    private suspend fun fetchCdnKey(document: Document, chapterUrl: String): String {
        val script = document.selectFirst("script:containsData(flavorReaderData)")!!.data()

        val formBody = FormBody.Builder()
            .add("action", "flavor_cdn_get_key")
            .add("nonce", script.extract(CDN_NONCE_REGEX))
            .add("chapter_id", document.selectFirst(".reader[data-chapter-id]")!!.attr("data-chapter-id"))
            .build()

        val response = client.post("$baseUrl/wp-admin/admin-ajax.php", Fetch.XHR.from(chapterUrl), formBody)

        return response.parseAs<CdnKeyResponse>().data.key
    }

    // LiteSpeed lazy-load
    private fun Element.imageUrl(): String = absUrl(if (hasAttr("data-src")) "data-src" else "src")

    private fun String.extract(regex: Regex): String = regex.find(this)!!.groupValues[1]

    private fun imageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment ?: return response
        val keyBytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(fragment)

        return response.aesDecryptWithPrependedIv(ivSize = 12, contentType = JPEG_MEDIA_TYPE) { iv ->
            aesGcm(keyBytes, iv)
        }
    }

    companion object {
        private val NUMBER_REGEX = Regex("""\d+(?:\.\d+)?""")
        private val AJAX_NONCE_REGEX = Regex(""""nonce"\s*:\s*"([^"]+)"""")
        private val CDN_NONCE_REGEX = Regex("""cdnNonce\s*:\s*['"]([^'"]+)""")
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
    }
}
