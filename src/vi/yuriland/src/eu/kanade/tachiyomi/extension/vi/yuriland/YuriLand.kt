package eu.kanade.tachiyomi.extension.vi.yuriland

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.ownTextOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.Calendar
import kotlin.time.Instant

@Source
abstract class YuriLand : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    private val ajaxHeaders: Headers
        get() = headersBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .set("Accept", "application/json")
            .build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(listingUrl(page, "views"))

    private fun listingUrl(page: Int, sort: String): HttpUrl = "$baseUrl/latest-updated".toHttpUrl().newBuilder().apply {
        if (page > 1) addPathSegment(page.toString())
        addQueryParameter("sort", sort)
        addQueryParameter("status", "")
    }.build()

    private suspend fun getMangaList(url: HttpUrl): MangasPage = parseMangaList(getDocument(url))

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select("article.book").mapNotNull { item ->
            val link = item.selectFirst("h3 a") ?: return@mapNotNull null
            val slug = link.absUrl("href").toHttpUrlOrNull()?.pathSegments?.getOrNull(1) ?: return@mapNotNull null
            val title = link.textOrNull() ?: return@mapNotNull null
            SManga(
                url = slug,
                title = title,
                thumbnailUrl = item.selectFirst("a.cover img")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.selectFirst("ul.pagination a[rel=next]") != null)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(listingUrl(page, ""))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/search".toHttpUrl().newBuilder().apply {
                if (page > 1) addPathSegment(page.toString())
                addQueryParameter("keyword", query.trim())
            }.build()
            return getMangaList(url)
        }
        return getMangaList(filterUrl(page, filters))
    }

    private fun filterUrl(page: Int, filters: FilterList): HttpUrl {
        val builder = "$baseUrl/filter".toHttpUrl().newBuilder()
        if (page > 1) builder.addPathSegment(page.toString())

        val included = mutableListOf<Int>()
        val excluded = mutableListOf<Int>()
        filters.forEach { filter ->
            when (filter) {
                is SelectFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let {
                    builder.addQueryParameter(filter.param, it)
                }
                is GenreFilter -> filter.state.forEach { genre ->
                    when {
                        genre.isIncluded() -> included += genre.id
                        genre.isExcluded() -> excluded += genre.id
                    }
                }
                else -> {}
            }
        }
        if (included.isNotEmpty()) builder.addQueryParameter("genres", included.joinToString(","))
        if (excluded.isNotEmpty()) builder.addQueryParameter("notGenres", excluded.joinToString(","))
        return builder.build()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "manga") return null
        val slug = segments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return parseMangaDetails(getDocument("$baseUrl/manga/$slug".toHttpUrl()), slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getDocument(getMangaUrl(manga).toHttpUrl())
        val team = document.metaValue("Nhóm dịch")
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url),
            chapters = parseChapterList(document, manga.url, team),
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    private fun parseMangaDetails(document: Document, slug: String): SManga {
        val statusText = document.selectFirst("article.detail .stats > span")?.text()?.lowercase().orEmpty()
        val status = when {
            "hoàn thành" in statusText -> SManga.Status.COMPLETED
            "tiến hành" in statusText -> SManga.Status.ONGOING
            "tạm ngưng" in statusText || "tạm dừng" in statusText -> SManga.Status.ON_HIATUS
            "hủy" in statusText -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        val altName = document.selectFirst("p.alt-names")?.textOrNull()
            ?.substringAfter("Tên khác:")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val team = document.metaValue("Nhóm dịch")
        val genres = document.select("div.genre-tags a").mapNotNull { it.textOrNull() }
        val author = document.metaValue("Tác giả")
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.joinToString()
            ?.ifEmpty { null }

        return SManga(
            url = slug,
            title = document.selectFirst("article.detail h1")!!.text(),
            altTitles = listOfNotNull(altName),
            thumbnailUrl = document.selectFirst("article.detail div.cover img")?.absUrl("src"),
            author = author,
            status = status,
            contentRating = if (genres.any { it.lowercase() in adultGenres }) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("div.desc > div.desc-body"))
                .build(),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            extraInfo = listOfNotNull(team?.let { SManga.ExtraInfo("Nhóm dịch", it) }),
            stats = SManga.Stats(
                views = document.selectFirst("article.detail .stats span[title='Lượt xem']")?.text()?.parseCount(),
                followers = document.selectFirst("article.detail .stats [data-follow-count]")?.text()?.parseCount(),
            ),
        )
    }

    private fun Document.metaValue(label: String): String? = select("dl.meta-rows > div")
        .firstOrNull { it.selectFirst("dt")?.text() == label }
        ?.selectFirst("dd")
        ?.textOrNull()
        ?.takeUnless { it.equals("Đang cập nhật", ignoreCase = true) }

    private fun parseChapterList(document: Document, mangaSlug: String, team: String?): List<SChapter> = document.select("ul#chapter-list a.listrow")
        .mapNotNull { link ->
            val chapterSlug = link.absUrl("href").toHttpUrlOrNull()?.pathSegments?.lastOrNull()
                ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = link.selectFirst("span.ch-name")?.textOrNull() ?: return@mapNotNull null
            val time = link.selectFirst("time")
            SChapter(
                url = chapterSlug,
                name = name,
                scanlators = listOfNotNull(team),
                dateUpload = Instant.tryParse(time?.attr("datetime")).takeIf { it != 0L }
                    ?: parseRelativeDate(time?.text()),
                memo = buildJsonObject { put("manga", mangaSlug) },
            )
        }

    private fun parseRelativeDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L

        val calendar = Calendar.getInstance()
        val number = numberRegex.find(dateStr)?.value?.toIntOrNull() ?: return 0L

        when {
            dateStr.contains("giây") -> calendar.add(Calendar.SECOND, -number)
            dateStr.contains("phút") -> calendar.add(Calendar.MINUTE, -number)
            dateStr.contains("giờ") -> calendar.add(Calendar.HOUR_OF_DAY, -number)
            dateStr.contains("ngày") -> calendar.add(Calendar.DAY_OF_MONTH, -number)
            dateStr.contains("tuần") -> calendar.add(Calendar.WEEK_OF_YEAR, -number)
            dateStr.contains("tháng") -> calendar.add(Calendar.MONTH, -number)
            dateStr.contains("năm") -> calendar.add(Calendar.YEAR, -number)
            else -> return 0L
        }

        return calendar.timeInMillis
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val mangaSlug = chapter.memo["manga"]?.stringOrNull ?: error("Missing manga slug for chapter ${chapter.url}")
        return "$baseUrl/manga/$mangaSlug/${chapter.url}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val container = getDocument(chapterUrl.toHttpUrl()).selectFirst("div[data-chapter-images]") ?: return emptyList()
        val imageUrls = if (container.hasAttr("data-loaded")) {
            container.select("img").mapNotNull { it.absUrl("src").takeIf(String::isNotEmpty) }
        } else {
            fetchChapterImages(container.attr("data-chapter-images"), chapterUrl)
        }
        return imageUrls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    private suspend fun fetchChapterImages(id: String, pageUrl: String): List<String> {
        val html = client.get("$baseUrl/ajax/image/list/chap/$id", ajaxHeaders, Fetch.XHR.from(pageUrl))
            .parseAs<ChapterImagesResponse>().html ?: return emptyList()
        return Jsoup.parseBodyFragment(html, baseUrl).select("img")
            .mapNotNull { it.absUrl("src").takeIf(String::isNotEmpty) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = parseFilterData(getDocument("$baseUrl/filter".toHttpUrl())).toJsonElement()

    private fun parseFilterData(document: Document): FilterData {
        val form = document.selectFirst("form.filter-panel") ?: error("Missing filter form")
        val selectFields = form.select("select[name]").map { select ->
            val param = select.attr("name")
            val label = select.parent()?.ownTextOrNull() ?: error("Missing label for filter $param")
            val options = select.select("option").map { option -> SelectOption(option.text(), option.attr("value")) }
            SelectField(param, label, options)
        }
        val genreLabel = document.selectFirst("p.filter-legend")?.ownTextOrNull() ?: error("Missing genre label")
        val genreHint = document.selectFirst("p.filter-legend span.sub")?.textOrNull() ?: error("Missing genre hint")
        val genres = form.select("label.genre-check").mapNotNull { label ->
            val input = label.selectFirst("input") ?: return@mapNotNull null
            val id = input.attr("value").toIntOrNull() ?: return@mapNotNull null
            val name = label.selectFirst("span")?.textOrNull() ?: return@mapNotNull null
            GenreOption(name, id)
        }
        return FilterData(selectFields, genreLabel, genreHint, genres)
    }

    override fun getFilterList(data: JsonElement?): FilterList = data?.parseAs<FilterData>()?.let(::getFilters) ?: FilterList()

    private suspend fun getDocument(url: HttpUrl): Document = client.get(url, Fetch.DOCUMENT).asJsoup()

    private val adultGenres = setOf("adult", "nsfw")
    private val numberRegex = Regex("""\d+""")
}
