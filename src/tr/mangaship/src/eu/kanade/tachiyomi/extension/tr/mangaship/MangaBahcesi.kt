package eu.kanade.tachiyomi.extension.tr.mangaship

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@Source
abstract class MangaBahcesi : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::pageInterceptor)

    private fun pageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = request.url.fragment ?: return chain.proceed(request)

        var response = chain.proceed(request)
        if (response.code == 403) {
            response.close()
            val chapterUrl = request.tag(Page::class.java)!!.url
            chain.proceed(request.newBuilder().url(chapterUrl).fetch(Fetch.DOCUMENT).build()).close()
            response = chain.proceed(request)
        }
        if (!response.isSuccessful) return response

        return response.aesDecryptWithPrependedIv(37) { header ->
            aesGcm(Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(key), header.copyOfRange(25, 37)).apply { updateAAD(header) }
        }
    }

    override suspend fun getPopularMangaList(page: Int) = parseMangas(
        client.get(
            "$baseUrl/Tr/PopulerMangalar?page=$page",
            Fetch.DOCUMENT,
        ),
    )

    override suspend fun getLatestMangaList(page: Int) = parseMangas(
        client.get(
            "$baseUrl/Tr/YeniMangalar?page=$page",
            Fetch.DOCUMENT,
        ),
    )

    private fun parseMangas(response: Response): MangasPage {
        val doc = response.asJsoup()
        val mangas = doc.select("article.series-card").map { element ->
            SManga(
                url = element.selectFirst("a.series-card__link")!!.absUrl("href").toHttpUrl().pathSegments.joinToString("/", "/"),
                title = element.selectFirst(".series-card__title")!!.text(),
                thumbnailUrl = element.selectFirst("img.series-card__image")!!.absUrl("src"),
            )
        }

        // the "next" arrow stays on the last page, just with a javascript:void(0) href
        val hasNextPage = doc.selectFirst("ul.pagination a.lastpage")
            ?.attr("href")?.startsWith("javascript") == false
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(2)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.getOrNull(1) != "Manga" || slug.isNullOrEmpty()) return null
        val document = client.get("$baseUrl/Tr/Manga/$slug/", Fetch.DOCUMENT).asJsoup()
        return parseDetails(document).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("Tr")
            addPathSegment("Search")
            addQueryParameter("tur", "Manga")

            if (query.isNotBlank()) {
                addQueryParameter("kelime", query)
            }

            filters.firstInstanceOrNull<TypeFilter>()?.let {
                addQueryParameter("mangaTuru", it.toUriPart())
            }

            filters.firstInstanceOrNull<StatusFilter>()?.let {
                addQueryParameter("durum", it.toUriPart())
            }

            filters.firstInstanceOrNull<GenreFilter>()?.state
                ?.filter { it.state }
                ?.forEach {
                    addQueryParameter("kategori", it.id)
                }

            addQueryParameter("page", page.toString())
        }.build()

        val response = client.get(url, Fetch.DOCUMENT)
        // a single exact match redirects straight to the manga page
        if (response.request.url.pathSegments.getOrNull(1) == "Manga") {
            return MangasPage(listOf(parseDetails(response.asJsoup())), false)
        }

        return parseMangas(response)
    }

    override val supportsRelatedMangas = true

    override val supportRelatedMangasBySearch = true

    override suspend fun getRelatedMangaList(manga: SManga) = parseMangas(client.get(getMangaUrl(manga), Fetch.DOCUMENT)).mangas

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val doc = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = parseDetails(doc)

        return SMangaUpdate(details, parseChapters(doc))
    }

    private fun parseDetails(document: Document): SManga {
        val facts = document.select("dl.manga-detail__facts > div")
            .associate { it.selectFirst("dt")!!.text() to it.selectFirst("dd")!!.text() }

        return SManga(
            url = document.location().toHttpUrl().pathSegments.joinToString("/", "/"),
            title = document.selectFirst("h1.manga-detail__title")!!.text(),
            altTitles = listOfNotNull(facts["Diğer adı"]),
            thumbnailUrl = document.selectFirst("div#mangaKapakRes img")!!.absUrl("src"),
            author = facts["Yazar"]?.takeIf { it != "--" },
            status = when (document.selectFirst("div.manga-detail__badges span")!!.text()) {
                "Devam ediyor" -> SManga.Status.ONGOING
                "Tamamlandı" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(document.selectFirst("div.manga-detail__badges a")!!.text()),
            rating = SManga.Rating.of(
                document.selectFirst("[data-rating-average]")!!.text().replace(',', '.').toDoubleOrNull(),
                max = 5,
                votes = document.selectFirst("[data-rating-count]")!!.text().parseCount(),
            ),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("div.manga-detail__description-copy"))
                .build(),
            genres = document.select("div.manga-detail__badges a, div.manga-detail__genres a").map { it.text() },
            extraInfo = listOf("Yıl", "Ekleyen").map { SManga.ExtraInfo(it, facts[it]) },
        )
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select("div.plylist-single").map { element ->
        val link = element.selectFirst(".plylist-single-content > a")!!
        val isVip = element.selectFirst("span:contains(VIP)") != null

        SChapter(
            url = link.absUrl("href").toHttpUrl().pathSegments.joinToString("/", "/"),
            name = link.text(),
            // Mihon reads "120.Bölüm" as 120.2
            number = link.attr("href").substringAfterLast('/').replace(',', '.').toDoubleOrNull() ?: Double.NaN,
            dateUpload = parseDate(element.selectFirst(".manga-detail__chapter-date")!!.text()),
            contentAccess = if (isVip) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            stats = SChapter.Stats(views = element.selectFirst(".view-movi")!!.text().parseCount()),
        )
    }

    // VIP chapters come without a reader unless logged in as a VIP member
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val reader = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().selectFirst("[data-binary-manifest]") ?: return emptyList()
        return client.get(reader.absUrl("data-binary-manifest"), Fetch.XHR.from(chapterUrl)).parseAs<Manifest>().toPages(chapterUrl)
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .tag(Page::class.java, page)
        .fetch(Fetch.XHR.from(page.url))
        .build()

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$baseUrl/Tr/Mangalar", Fetch.DOCUMENT)
        .asJsoup()
        .select("label.catalog-search__option:has(input[name=kategori])")
        .associate { it.text() to it.selectFirst("input")!!.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOf<Filter<*>>(
            TypeFilter(),
            StatusFilter(),
        ) + buildList {
            val genres = data?.parseAs<Map<String, String>>().orEmpty()
            if (genres.isNotEmpty()) {
                add(
                    GenreFilter(genres.map { Genre(it.key, it.value) }),
                )
            }
        },
    )

    private fun parseDate(date: String): Long {
        val amount = date.substringBefore(' ').toIntOrNull() ?: 0
        val unit = when {
            "dakika" in date -> 1.minutes
            "saat" in date -> 1.hours
            "gün" in date -> 1.days
            "hafta" in date -> 7.days
            "ay" in date -> 30.days
            "yıl" in date -> 365.days
            else -> Duration.ZERO
        }
        return (Clock.System.now() - unit * amount).toEpochMilliseconds()
    }
}
