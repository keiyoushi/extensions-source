package eu.kanade.tachiyomi.extension.vi.fapmanga

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toMarkdown
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class FapManga : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(listingUrl(page, sort = "popular"))

    private fun listingUrl(page: Int, sort: String? = null): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("truyen-hentai")
        .apply {
            sort?.let { addQueryParameter("sort", it) }
            if (page > 1) addQueryParameter("page", page.toString())
        }
        .build()

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        return MangasPage(
            mangas = document.select("article.manga-card").mapNotNull { it.toSManga() },
            hasNextPage = document.selectFirst(".pagination a[rel=next], .pagination a[title=Sau]") != null,
        )
    }

    private fun Element.toSManga(): SManga? {
        val link = selectFirst("a.manga-card-link") ?: return null
        val slug = link.absUrl("href").toHttpUrlOrNull()?.pathSegments?.lastOrNull() ?: return null
        val title = link.attrOrNull("title") ?: link.selectFirst(".title")?.textOrNull() ?: return null

        return SManga(
            url = slug,
            title = title,
            thumbnailUrl = selectFirst("img")?.attrOrNull("abs:src"),
        )
    }

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(listingUrl(page))

    // ============================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selectedSlug

        val url = when {
            query.isNotBlank() -> searchUrl(query, page)
            genre != null -> genreUrl(genre, page)
            else -> listingUrl(page)
        }

        return getMangaList(url)
    }

    private fun searchUrl(query: String, page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addQueryParameter("s", query)
        .apply { if (page > 1) addQueryParameter("page", page.toString()) }
        .build()

    private fun genreUrl(slug: String, page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("the-loai")
        .addPathSegment(slug)
        .apply { if (page > 1) addQueryParameter("page", page.toString()) }
        .build()

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/the-loai", Fetch.DOCUMENT)
        .asJsoup()
        .select(".tag-cloud a.badge")
        .mapNotNull { element ->
            val slug = element.absUrl("href").toHttpUrlOrNull()?.pathSegments?.lastOrNull() ?: return@mapNotNull null
            val name = element.text().replace(genreCount, "")
            name.takeIf { it.isNotEmpty() }?.let { Genre(it, slug) }
        }
        .distinctBy { it.slug }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>().orEmpty()

        return FilterList(
            buildList {
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    private val genreCount = Regex("""\s*\(\d+\)$""")

    private class GenreFilter(genres: List<Genre>) :
        Filter.Select<String>(
            "Thể loại",
            arrayOf("Tất cả") + genres.map { it.name }.toTypedArray(),
        ) {
        private val slugs = genres.map { it.slug }

        val selectedSlug: String? get() = slugs.getOrNull(state - 1)
    }

    // ============================== Details ===============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] != "truyen-hentai") return null

        val slug = segments[1].takeIf { it.isNotBlank() } ?: return null

        return fetchMangaDocument(slug).toMangaDetails(slug)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/truyen-hentai/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = fetchMangaDocument(manga.url)

        return SMangaUpdate(document.toMangaDetails(manga.url), document.toChapterList())
    }

    private suspend fun fetchMangaDocument(slug: String): Document = client.get("$baseUrl/truyen-hentai/$slug", Fetch.DOCUMENT).asJsoup()

    private fun Document.toMangaDetails(slug: String): SManga = SManga(
        url = slug,
        title = selectFirst(".manga-hero-info h1")?.textOrNull() ?: throw IllegalStateException("Title not found for $slug"),
        thumbnailUrl = selectFirst(".manga-hero-cover img")?.attrOrNull("abs:src"),
        description = selectFirst(".manga-hero-desc")?.toMarkdown(),
    )

    private fun Document.toChapterList(): List<SChapter> = select("#chapterList .chapter-list-item").mapNotNull { element ->
        val href = element.absUrl("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = element.selectFirst(".chapter-list-title")?.textOrNull() ?: return@mapNotNull null

        SChapter(url = href, name = if (name == "Đọc ngay") "Oneshot" else name).apply {
            setUrlWithoutDomain(href)
        }
    }

    // ============================== Chapters ==============================

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.url}"

    // ============================== Related ===============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = fetchMangaDocument(manga.url)
        .select(".card-grid article.manga-card")
        .mapNotNull { it.toSManga() }

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$baseUrl${chapter.url}", Fetch.DOCUMENT)
        .asJsoup()
        .select("#reader img")
        .mapIndexedNotNull { index, image ->
            val imageUrl = image.absUrl("src").toHttpUrlOrNull()?.newBuilder()?.query(null)?.build()?.toString()
            imageUrl?.let { Page(index, imageUrl = it) }
        }
}

@Serializable
class Genre(val name: String, val slug: String)
