package eu.kanade.tachiyomi.extension.en.batcave

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.lib.cronet.isCronet
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.network.setMobileUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.ownTextOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale
import kotlin.time.Duration.Companion.minutes

@Source
abstract class BatCave : KeiSource() {

    override fun Headers.Builder.configureHeaders() = setMobileUserAgent()

    // Use client to sync cookies with WebView and intercept the DLE Guard redirect.
    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(DleGuardResolver.interceptor(baseUrl))
        addInterceptor(::requireCronet)
        rateLimit(5, 1.minutes) { it.isPagesRequest() }
        cronet()
    }

    private fun requireCronet(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val needsCronet = response.code == 403 || response.request.url.isPagesRequest()
        if (needsCronet && !response.isCronet) {
            response.close()
            throw IOException("Cronet (Google Play Services) is required")
        }
        return response
    }

    private fun HttpUrl.isPagesRequest() = queryParameter("action") == PAGES_ACTION

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("comix")
            if (page > 1) {
                addPathSegments("page/$page")
            }
            addPathSegment("")
        }.build()

        val body = FormBody.Builder()
            .add("dlenewssortby", "rating")
            .add("dledirection", "desc")
            .add("set_new_sort", "dle_sort_cat_1")
            .add("set_direction_sort", "dle_direction_cat_1")
            .build()

        return parseSearchMangas(client.post(url, Fetch.DOCUMENT, body))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (page > 1) {
                addPathSegments("page/$page")
                addPathSegment("")
            }
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val entries = document.select("#content-load > .latest.grid-item").mapNotNull { element ->
            val link = element.selectFirst(".latest__title > a")!!
            SManga(
                url = getUrlWithoutDomain(link.absUrl("href")),
                title = link.ownTextOrNull() ?: return@mapNotNull null,
                // The size the other lists use
                thumbnailUrl = element.selectFirst("img")?.absUrl("src")?.replace("/120x180/", "/300x450/"),
            )
        }

        val hasNextPage = document.selectFirst("li.pagination a[href]") != null

        return MangasPage(entries, hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = baseUrl.toHttpUrl().newBuilder().apply {
                addPathSegment("search")
                addPathSegment(query)
                if (page > 1) {
                    addPathSegment("page")
                    addPathSegment(page.toString())
                }
                addPathSegment("")
            }.build()
            return parseSearchMangas(client.get(url, Fetch.DOCUMENT))
        }

        val filterPath = buildString {
            filters.filterIsInstance<UrlPartFilter>().forEach { it.addFilterToUrl(this) }
        }

        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("ComicList")

            if (filterPath.isNotEmpty()) {
                addPathSegments(filterPath)
            } else {
                // Send something to force ComicList
                addPathSegment("y[from]=1926")
                addPathSegment("y[to]=${Calendar.getInstance().get(Calendar.YEAR)}")
            }
            if (page > 1) {
                addPathSegments("page/$page")
            }
            addPathSegment("")
        }.build()

        val sort = filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()

        val body = FormBody.Builder()
            .add("dlenewssortby", sort.getSort())
            .add("dledirection", sort.getDirection())
            .add("set_new_sort", "dle_sort_xfilter")
            .add("set_direction_sort", "dle_direction_xfilter")
            .build()

        return parseSearchMangas(client.post(url, Fetch.DOCUMENT, body))
    }

    private fun parseSearchMangas(response: Response): MangasPage {
        val document = response.asJsoup()

        val entries = document.select("#dle-content > .readed").map { element ->
            val link = element.selectFirst(".readed__title > a")!!
            SManga(
                url = getUrlWithoutDomain(link.absUrl("href")),
                title = link.ownText(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("data-src"),
            )
        }
        val hasNextPage = document.selectFirst("div.pagination__pages")
            ?.children()?.last()?.tagName() == "a"

        return MangasPage(entries, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || !MANGA_PATH.matches(url.encodedPath)) return null
        return parseMangaDetails(client.get(url, Fetch.DOCUMENT).asJsoup()).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document), parseChapterList(document))
    }

    private fun parseMangaDetails(document: Document) = SManga(
        url = getUrlWithoutDomain(document.location()),
        title = document.selectFirst("header.page__header h1")!!.text(),
        thumbnailUrl = document.selectFirst("div.page__poster img")?.absUrl("src"),
        author = document.getPageListItem("Writer"),
        artist = document.getPageListItem("Artist"),
        status = when (document.getPageListItem("Release type")) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        contentRating = when (document.selectFirst(".page__poster .poster__label--age")?.text()) {
            "13+" -> SManga.ContentRating.Teen
            "18+" -> SManga.ContentRating.Adults
            else -> null
        },
        rating = document.parseRating(),
        description = MarkdownDescription.Builder().description(document.selectFirst("div.page__text")).build(),
        genres = document.select("div.page__tags a[href*=/ComicList/g=]").eachText() + "Comic",
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", document.getPageListItem("Publisher")),
            SManga.ExtraInfo("Year", document.getPageListItem("Year")),
        ),
        memo = buildJsonObject {
            val similar = document.select(".page__similar-panel.is-active .scroller-2 a.poster").mapNotNull {
                RelatedComic(
                    name = it.selectFirst(".poster__title")?.textOrNull() ?: return@mapNotNull null,
                    url = it.absUrl("href"),
                    thumbnail = it.selectFirst("img")?.absUrl("src"),
                )
            }
            put("similarComics", similar.toJsonElement())
        },
    )

    // Unrated comics show a score of 0 with 0 votes
    private fun Document.parseRating(): SManga.Rating? {
        val votes = selectFirst(".page__poster-rating-votes [data-vote-num-id]")?.text()?.parseCount()?.takeIf { it > 0 } ?: return null
        return SManga.Rating.of(selectFirst(".page__poster-rating-score")?.text()?.toDoubleOrNull(), max = 5, votes = votes)
    }

    private fun Document.getPageListItem(label: String): String? = selectFirst(".page__list > li:has(> div:contains($label))")
        ?.text()?.substringAfter(":")?.trim()?.ifEmpty { null }

    private fun parseChapterList(document: Document): List<SChapter> {
        val data = document.parseData<Chapters>()

        return data.chapters.map { chapter ->
            SChapter(
                url = "/reader/${data.comicId}/${chapter.id}${data.xhash}",
                name = chapter.title,
                number = chapter.number,
                dateUpload = dateFormat.tryParseDate(chapter.date),
            )
        }
    }

    private inline fun <reified T> Document.parseData(): T = selectFirst("script:containsData(window.__DATA__ = )")!!.data()
        .substringAfter("window.__DATA__ = ")
        .substringBefore("window.__DATA__")
        .substringBeforeLast(";")
        .parseAs()

    private val dateFormat = DateTimeFormatter.ofPattern("d.M.yyyy", Locale.ROOT)

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val related = manga.memo["similarComics"]

        return related?.parseAs<List<RelatedComic>>()?.map {
            SManga(url = getUrlWithoutDomain(it.url), title = it.name, thumbnailUrl = it.thumbnail)
        }.orEmpty()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val readerUrl = getChapterUrl(chapter)
        val reader = client.get(readerUrl, Fetch.DOCUMENT).asJsoup().parseData<ReaderData>()
        val data = client.post(
            "$baseUrl/engine/ajax/controller.php?mod=api&action=$PAGES_ACTION",
            Fetch.XHR.from(readerUrl),
            reader.solve().toJsonRequestBody(),
        ).parseAs<PagesResponse>().data
        if (data.pages > 1 && data.images[1] == reader.images[1]) {
            throw Exception("Unsupported platform or chapter limit reached, try again in 10 minutes")
        }

        return data.images.take(data.pages).mapIndexed { idx, img ->
            val imageUrl = if (img.startsWith("http")) img.trim() else baseUrl + img.trim()
            Page(idx, url = readerUrl, imageUrl = imageUrl)
        }
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .header("Referer", page.url.ifEmpty { "$baseUrl/" })
        .build()

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/comix/", Fetch.DOCUMENT).asJsoup()
        .selectFirst("script:containsData(window.__XFILTER__)")!!.data()
        .substringAfter("window.__XFILTER__ = ")
        .substringBeforeLast(";")
        .parseAs<XFilters>().filterItems.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<XFilterItems>()

        val filters = mutableListOf(
            Filter.Header("Filters don't work with text search"),
            Filter.Separator(),
            SortFilter(),
            YearFilter(),
        )

        val publishers = filterData?.publisher?.values?.map { it.value to it.id }.orEmpty()
        val genres = filterData?.genre?.values?.map { it.value to it.id }.orEmpty()
        val ageRatings = filterData?.ageRating?.values?.map { it.value to it.id }.orEmpty()

        if (publishers.isNotEmpty()) {
            filters.add(PublisherFilter(publishers))
        }
        if (genres.isNotEmpty()) {
            filters.add(GenreFilter(genres))
        }
        if (ageRatings.isNotEmpty()) {
            filters.add(AgeRatingFilter(ageRatings))
        }
        return FilterList(filters)
    }

    companion object {
        private val MANGA_PATH = Regex("""/\d+-.+\.html""")
        private const val PAGES_ACTION = "reader/getChapterData"
    }
}
