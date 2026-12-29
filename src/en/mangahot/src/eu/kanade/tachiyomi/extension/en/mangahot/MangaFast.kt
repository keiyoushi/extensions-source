package eu.kanade.tachiyomi.extension.en.mangahot

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class MangaFast : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "views") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val path = if (page > 1) "/browse/page/$page/" else "/browse/"
        val document = client.get("$baseUrl$path".toHttpUrl().newBuilder().apply(parameters).build(), Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.manga-card").map {
            val link = it.selectFirst("a.manga-title")!!
            createManga(link.absUrl("href"), link.text(), it.selectFirst("img.manga-thumb"))
        }
        return MangasPage(mangas, document.selectFirst("a.page-btn[aria-label=Next page]") != null)
    }

    // Entries saved from MangaHot have its post numbers as url, which are other series here: read the path in memo
    private fun createManga(url: String, title: String, cover: Element?): SManga {
        val slug = url.toHttpUrl().pathSegments[1]
        return SManga(
            url = slug,
            title = title,
            thumbnailUrl = cover?.absUrl("src")?.replace(COVER_SIZE, ""),
            memo = buildJsonObject { put("path", "/manga/$slug/") },
        )
    }

    override fun getMangaUrl(manga: SManga) = baseUrl + manga.memo.getString("path")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga" || slug.isNullOrEmpty()) return null
        return parseDetails(client.get("$baseUrl/manga/$slug/", Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) parseDetails(getMangaPage(manga)) else manga },
        chapters = { if (fetchChapters) getChapterList(manga.memo.getString("path")) else chapters },
    )

    private suspend fun getMangaPage(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    private fun parseDetails(document: Document) = createManga(
        document.location(),
        document.selectFirst("h1.detail-heading")!!.text(),
        document.selectFirst("img.detail-cover"),
    ).apply {
        val badges = document.select(".detail-desktop-badges .detail-badge")
        val type = badges.first()!!.text()
        altTitles = document.select(".detail-alt-primary, .alt-title-line").map { it.text() }
        artist = document.credits("Art")
        author = document.credits("Story")
        status = when (badges.firstOrNull { it.hasClass("detail-badge-status") }?.text()) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            "Hiatus" -> SManga.Status.ON_HIATUS
            "Canceled" -> SManga.Status.CANCELLED
            "Upcoming" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        }
        originalLanguage = comicTypeLanguage(type)
        contentRating = when (badges.firstOrNull { it.hasClass("detail-badge-rating") }?.text()) {
            "Safe" -> SManga.ContentRating.Everyone
            "Suggestive" -> SManga.ContentRating.Teen
            "Erotica" -> SManga.ContentRating.Mature
            "Pornographic" -> SManga.ContentRating.Adults
            else -> null
        }
        rating = document.selectFirst(".detail-rating-count:contains(users)")?.let {
            SManga.Rating.of(document.selectFirst(".detail-rating")!!.text().toDouble(), 5, it.text().parseCount())
        }
        description = MarkdownDescription.Builder().description(document.selectFirst("#detailSynopsis")).build()
        genres = (listOf(type) + document.select(".detail-genres a.genre-tag:not(.tracker-tag)").map { it.text() }).distinct()
        extraInfo = listOf(
            SManga.ExtraInfo("Release", badges.firstOrNull { YEAR.matches(it.text()) }?.text()),
            SManga.ExtraInfo("Publisher", document.select(".detail-publishers .genre-tag").map { it.text() }),
        )
        trackers = SManga.Trackers(
            aniList = document.trackerId("anilist.co"),
            mangaUpdates = document.trackerId("mangaupdates.com")?.toLongOrNull(36)?.toString(),
        )
        stats = SManga.Stats(followers = document.selectFirst(".detail-meta-stat:contains(followed) .detail-meta-val")?.text()?.parseCount())
        initialized = true
    }

    private fun Document.credits(role: String) = select(".detail-credit-group:has(.detail-credit-label:containsOwn($role)) a.meta-link")
        .joinToString { it.text() }.ifEmpty { null }

    private fun Document.trackerId(host: String) = selectFirst("a.tracker-tag[href*=$host]")
        ?.absUrl("href")?.toHttpUrl()?.pathSegments?.get(1)

    private suspend fun getChapterList(mangaPath: String): List<SChapter> {
        val url = "$baseUrl/wp-json/mm/v1/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("manga", mangaPath.removePrefix("/manga/").removeSuffix("/"))
            .addQueryParameter("limit", "100")
            .build()
        val chapters = mutableListOf<SChapter>()
        var page = 1
        do {
            val pageUrl = url.newBuilder().addQueryParameter("page", page.toString()).build()
            val result = client.get(pageUrl, Fetch.XHR).parseAs<ChaptersDto>()
            result.html.asJsoup(baseUrl).select("li.chapter-item").mapTo(chapters) { parseChapter(it, mangaPath) }
        } while (page++ < result.pages)
        return chapters
    }

    private fun parseChapter(element: Element, mangaPath: String): SChapter {
        val link = element.selectFirst("a.chapter-link")!!
        return SChapter(
            url = link.absUrl("href").toHttpUrl().pathSegments[2],
            name = link.text(),
            number = element.attr("data-cnum").toDouble(),
            dateUpload = Instant.parse(element.selectFirst("time.chapter-time")!!.attr("datetime")).toEpochMilliseconds(),
            stats = SChapter.Stats(likes = element.selectFirst(".likes-count")!!.text().parseCount()),
            memo = buildJsonObject { put("mangaPath", mangaPath) },
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getMangaPage(manga).select("aside.related-card a.related-item").map {
        createManga(it.absUrl("href"), it.selectFirst(".related-title")!!.text(), it.selectFirst("img.related-thumb"))
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl${chapter.memo.getString("mangaPath")}${chapter.url}/"

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("img.reader-page-img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/browse/", Fetch.DOCUMENT).asJsoup()
        .select(".fdrop-genre-grid button")
        .map { GenreDto(it.text(), it.attr("data-term-id")) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter())
            add(contentRatingFilter())
            add(typeFilter())
            add(statusFilter())
            add(demographicFilter())
            add(TextFilter("Year from", "year_from"))
            add(TextFilter("Year to", "year_to"))
            add(TextFilter("Minimum chapters", "min_chap"))
            add(TextFilter("Maximum chapters", "max_chap"))
            data?.parseAs<List<GenreDto>>()?.let {
                add(GenreMatchFilter())
                add(genreFilter(it))
            }
        },
    )

    companion object {
        private val COVER_SIZE = Regex("""-\d+x\d+(?=\.\w+$)""")
        private val YEAR = Regex("""\d{4}""")
    }
}
