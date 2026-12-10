package eu.kanade.tachiyomi.extension.all.inkrush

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class Inkwell : KeiSource() {

    override val supportsRelatedMangas = true

    override suspend fun getPopularMangaList(page: Int): MangasPage = getCatalog(page) {}

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCatalog(page) {
        addQueryParameter("sort", "latest")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val author = filters.firstInstanceOrNull<AuthorFilter>()?.state.orEmpty()
        if (author.isNotEmpty()) return getAuthor(author)
        return getCatalog(page) {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
        }
    }

    private suspend fun getCatalog(page: Int, params: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("search")
            .addQueryParameter("lang", lang)
            .apply(params)
            .addQueryParameter("page", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val hasNextPage = document.select("a[href*=page=]").any {
            it.absUrl("href").toHttpUrl().queryParameter("page") == (page + 1).toString()
        }
        return MangasPage(document.toMangaList(), hasNextPage)
    }

    private suspend fun getAuthor(name: String): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("author")
            .addQueryParameter("name", name)
            .build()
        return MangasPage(client.get(url, Fetch.DOCUMENT).asJsoup().toMangaList(), false)
    }

    private fun Document.toMangaList(): List<SManga> = select("article.comic-card").map { card ->
        val link = card.selectFirst("h3 a")!!
        SManga(
            url = link.absUrl("href").toHttpUrl().pathSegments[1],
            title = link.text(),
            thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val chapterList = document.extractNextJs<ChapterListDto> { it is JsonObject && "chapters" in it && "title" in it }!!
        return SMangaUpdate(
            document.toSManga(manga.url),
            chapterList.chapters.map { it.toSChapter() },
        )
    }

    private fun Document.toSManga(id: String): SManga {
        val identity = selectFirst(".title-identity")!!
        val credits = select(".title-details dl > div").associate { credit ->
            credit.selectFirst("dt")!!.text() to credit.selectFirst("dd")!!.let { dd ->
                dd.select("a").map { it.text() }.ifEmpty { listOf(dd.text()) }.joinToString()
            }
        }
        return SManga(
            url = id,
            title = identity.selectFirst("h1")!!.text(),
            thumbnailUrl = selectFirst(".title-overview img")?.absUrl("src"),
            author = credits.entries.firstOrNull { it.key.startsWith("Author") }?.value,
            artist = credits.entries.firstOrNull { it.key.startsWith("Art") }?.value,
            status = when (identity.selectFirst("span:containsOwn(●)")?.ownText()?.substringAfter("● ")?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "on hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .description(selectFirst(".title-details details p"), keepNewlines = true)
                .build(),
            genre = (
                // Badges: language, format, status
                listOfNotNull(identity.select("span:not(:containsOwn(●))").getOrNull(1)?.text()) +
                    select(".title-details ul[aria-label=Genres] li").map { it.text() }
                ).joinToString(),
            initialized = true,
        )
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("api/manga")
            .addPathSegment(manga.url)
            .addPathSegment("related")
            .build()
        return client.get(url, Fetch.XHR.from(getMangaUrl(manga))).parseAs<RelatedDto>().items.map { it.toSManga(baseUrl) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = getReader(getChapterUrl(chapter)).pages.mapIndexed { index, path ->
        Page(index, imageUrl = baseUrl.toHttpUrl().resolve(path)!!.toString())
    }

    private suspend fun getReader(url: String): ReaderDto = client.get(url, Fetch.DOCUMENT).asJsoup()
        .extractNextJs<ReaderDto> { it is JsonObject && "pages" in it && "chapter" in it }!!

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        TypeFilter(),
        GenreFilter(),
        StatusFilter(),
        SortFilter(),
        MinChaptersFilter(),
        AuthorFilter(),
    )

    override fun getMangaUrl(manga: SManga): String = pageUrl("title", manga.url)

    override fun getChapterUrl(chapter: SChapter): String = pageUrl("read", chapter.url)

    private fun pageUrl(type: String, id: String): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(type)
        .addPathSegment(id)
        .toString()

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "author") return super.getMangasByUrl(url, page)
        val author = url.queryParameter("name") ?: return super.getMangasByUrl(url, page)
        return getAuthor(author)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = when (url.pathSegments.firstOrNull()) {
            "title" -> url.pathSegments.getOrNull(1)
            "read" -> url.pathSegments.getOrNull(1)?.let { getReader(pageUrl("read", it)).title.mangaId }
            else -> null
        } ?: return null
        return client.get(pageUrl("title", id), Fetch.DOCUMENT).asJsoup().toSManga(id)
    }
}
