package eu.kanade.tachiyomi.extension.th.mangathaiplus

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
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class MangaThaiPlus : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.select("article.pr-card").map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val path = if (page == 1) "" else "page/$page/"
        val document = client.get("$baseUrl/series/$path", Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select("article.card").map { it.toSManga() },
            hasNextPage = document.selectFirst(".pagination a[rel=next]") != null,
        )
    }

    private fun Element.toSManga(): SManga {
        val link = selectFirst("h3 a")!!
        return SManga(
            url = link.attr("href").slug(),
            title = link.text(),
            thumbnailUrl = selectFirst("img")!!.absUrl("src"),
        )
    }

    private fun String.slug() = removeSuffix("/").substringAfterLast('/')

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        // The whole catalog, which the site searches in the browser
        val index = client.get("$baseUrl/search-index.json", Fetch.XHR.from("$baseUrl/search/")).parseAs<IndexDto>()
        val words = query.split(' ')
        val mangas = index.mangas.filter { manga ->
            manga.matches(words) && filters.filterIsInstance<MangaFilter>().all { it.accepts(manga) }
        }
        val offset = (page - 1) * PAGE_SIZE
        val imageUrl = baseUrl.replace("://", "://img.")
        return MangasPage(
            mangas = mangas.drop(offset).take(PAGE_SIZE).map { it.toSManga(imageUrl) },
            hasNextPage = mangas.size > offset + PAGE_SIZE,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "series") return null
        // Lists are under the same path: /series/page/2/, /series/a-z/D/
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.endsWith("-th") } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document, manga.url), parseChapterList(document, manga.url))
    }

    private fun parseMangaDetails(document: Document, slug: String): SManga {
        val info = document.selectFirst(".info-col")!!
        val type = info.selectFirst("a[href^=/type/]")!!
        return SManga(
            url = slug,
            title = info.selectFirst("h1")!!.ownText(),
            altTitles = info.selectFirst(".alt-title")?.text()?.removeSurrounding("(", ")")?.split(" / ").orEmpty(),
            thumbnailUrl = document.selectFirst(".cover-col img")!!.absUrl("src"),
            artist = info.byline("นักวาด"),
            author = info.byline("ผู้แต่ง"),
            status = when (info.selectFirst(".status")!!.text()) {
                "รอตอนถัดไป" -> SManga.Status.ONGOING
                "จบแล้ว" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type.attr("href").slug()),
            rating = SManga.Rating.of(info.selectFirst(".rating")?.text()?.removePrefix("★")?.trim()?.toDouble(), max = 10),
            description = MarkdownDescription.Builder()
                .description(info.selectFirst(".synopsis"))
                .build(),
            genres = (listOf(type) + info.select(".genre")).map { it.text() },
        )
    }

    private fun Element.byline(label: String) = selectFirst(".byline > span:contains($label)")?.ownText()?.takeIf { it != "ไม่ระบุ" }

    private fun parseChapterList(document: Document, slug: String) = document.select("#chapter-list li").map {
        SChapter(
            url = it.selectFirst("a")!!.attr("href").slug(),
            name = it.selectFirst(".ch-name")!!.text(),
            number = it.attr("data-number").toDouble(),
            dateUpload = Instant.tryParse(it.selectFirst("time")?.attr("datetime")),
            memo = buildJsonObject { put(MANGA_SLUG, slug) },
        )
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.url}/"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/series/${chapter.memo.getString(MANGA_SLUG)}/${chapter.url}/"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().selectFirst(".reader")!!
        val images = reader.select(".reader-frame img").map { it.absUrl("src") }
        // The images after the third are in a script
        val moreImages = reader.selectFirst("script[data-reader-pages]")?.data()?.parseAs<List<ImageDto>>().orEmpty().map { it.src }
        return (images + moreImages).mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".related-grid article.card")
        .map { it.toSManga() }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/genres/", Fetch.DOCUMENT).asJsoup()
        .select(".genre-list a")
        .map { GenreDto(it.selectFirst(".g-th")!!.text(), it.attr("href").slug()) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreDto>>())

    companion object {
        private const val PAGE_SIZE = 60
        private const val MANGA_SLUG = "mangaSlug"
    }
}
