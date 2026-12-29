package eu.kanade.tachiyomi.extension.vi.thegioitruyen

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class TheGioiTruyen : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    // /truyen/ is the full list sorted by latest update
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = if (page == 1) "$baseUrl/truyen/" else "$baseUrl/truyen/page/$page/"
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document)
    }

    // No dedicated latest page on this site
    override val supportsLatest get() = false

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genreSlug = filters.firstInstanceOrNull<GenreFilter>()?.toSlug()

        if (query.isNotBlank()) {
            val url = baseUrl.toHttpUrl().newBuilder().apply {
                if (page > 1) {
                    addPathSegment("page")
                    addPathSegment(page.toString())
                }
                addQueryParameter("s", query)
                addQueryParameter("post_type", "truyen")
            }.build()
            val document = client.get(url, Fetch.DOCUMENT).asJsoup()
            return parseMangaList(document)
        }

        if (genreSlug != null) {
            val url = if (page == 1) {
                "$baseUrl/the-loai/$genreSlug/"
            } else {
                "$baseUrl/the-loai/$genreSlug/page/$page/"
            }
            val document = client.get(url, Fetch.DOCUMENT).asJsoup()
            return parseMangaList(document)
        }

        return getPopularMangaList(page)
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select(".tgt-card").mapNotNull { it.toSMangaOrNull() }
        val hasNextPage = document.selectFirst("a.next.page-numbers") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun Element.toSMangaOrNull(): SManga? {
        val link = selectFirst("a.tgt-card-title") ?: return null
        return SManga(
            url = link.absUrl("href").toStoredPath(),
            title = link.text(),
            thumbnailUrl = selectFirst(".tgt-card-thumb img")
                ?.let { it.attr("abs:src").ifEmpty { it.attr("abs:data-src") } }
                ?.takeIf { it.isNotBlank() },
        )
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] != "truyen") return null
        val mangaUrl = "/truyen/${segments[1]}/"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url, manga.memo),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(
        document: Document,
        mangaUrl: String,
        memo: JsonObject = JsonObject(emptyMap()),
    ): SManga {
        val title = document.selectFirst("h1.tgt-info-title")?.text()
            ?: document.selectFirst("p.tgt-sidebar-title")!!.text()
        val altTitles = document.selectFirst(".tgt-info-origin")?.text().orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }
            .distinct()

        var author: String? = null
        var status = SManga.Status.UNKNOWN
        var genres: List<String> = emptyList()
        val extra = mutableListOf<SManga.ExtraInfo>()
        document.select(".tgt-meta-table tr").forEach { row ->
            val label = row.selectFirst("th")?.text()?.lowercase() ?: return@forEach
            val value = row.selectFirst("td") ?: return@forEach
            when {
                "tác giả" in label -> author = value.text().takeIf { it.isNotBlank() }
                "tình trạng" in label -> status = parseStatus(value.text())
                "thể loại" in label -> genres = value.select("a")
                    .map { it.text() }
                    .filter { it.isNotEmpty() }
                "số chapter" in label -> value.text().takeIf { it.isNotEmpty() }
                    ?.let { extra += SManga.ExtraInfo("Số chương", it) }
                "cập nhật" in label -> value.text().takeIf { it.isNotEmpty() }
                    ?.let { extra += SManga.ExtraInfo("Cập nhật", it) }
            }
        }

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = document.selectFirst(".tgt-info-thumb img")?.attr("abs:src"),
            author = author,
            status = status,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".tgt-desc")?.wholeText())
                .build(),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            extraInfo = extra,
            memo = memo,
        )
    }

    private fun parseStatus(text: String): SManga.Status = when (text.lowercase()) {
        "đang phát hành" -> SManga.Status.ONGOING
        "hoàn thành" -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("a.tgt-chapter-item").map { item ->
        SChapter(
            url = item.absUrl("href").toStoredPath(),
            name = item.selectFirst(".tgt-chap-name")!!.text(),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".tgt-reader-pages img.tgt-reader-page")
            .mapIndexed { index, img ->
                Page(index, imageUrl = img.attr("abs:src"))
            }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/the-loai/", Fetch.DOCUMENT).asJsoup()
        val genres = document.select("a.tgt-genre-card").mapNotNull { card ->
            val name = card.selectFirst(".tgt-genre-name")?.text() ?: return@mapNotNull null
            val slug = card.absUrl("href").toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null
            GenreDto(name = name, slug = slug)
        }
        return genres.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreDto>>())

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return document.select(".tgt-similar-grid .tgt-card").mapNotNull { it.toSMangaOrNull() }
    }

    @Serializable
    class GenreDto(
        val name: String,
        val slug: String,
    )
}
