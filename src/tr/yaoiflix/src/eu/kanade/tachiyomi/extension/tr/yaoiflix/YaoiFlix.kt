package eu.kanade.tachiyomi.extension.tr.yaoiflix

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class YaoiFlix : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { it.host == baseUrl.toHttpUrl().host }

    // ============================== Popular ==============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = mangaList("populer", page)

    // ============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = mangaList("guncel", page)

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) {
            return mangaList(filters.firstInstanceOrNull<SortFilter>()?.value ?: "populer", page)
        }
        val url = "$baseUrl/arama".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("page", page.toString())
            .build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] != "manga") return null

        val path = "/manga/${segments[1]}"
        return mangaDetails(client.get(baseUrl + path, Fetch.DOCUMENT).asJsoup(), path).apply { initialized = true }
    }

    private suspend fun mangaList(sort: String, page: Int): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("sirala", sort)
            .addQueryParameter("page", page.toString())
            .build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    private fun parseMangaList(document: Document, page: Int): MangasPage {
        val mangas = document.select("main a[href^=/manga/]:has(h3)").map { card ->
            SManga(
                url = card.attr("href"),
                title = card.selectFirst("h3")!!.text(),
                thumbnailUrl = card.selectFirst("img")?.let(::coverUrl),
            )
        }
        val hasNextPage = document.selectFirst("a[href*=page=${page + 1}]") != null
        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Details ==============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val chapterList = document.extractNextJs<ChapterListDto>()!!
        return SMangaUpdate(mangaDetails(document, manga.url), chapterList.toSChapterList())
    }

    private fun mangaDetails(document: Document, url: String): SManga {
        val series = document.select("script[type=application/ld+json]")
            .first { "\"ComicSeries\"" in it.data() }
            .data().parseAs<SeriesDto>()
        val info = document.select("main dl > div").associate { it.selectFirst("dt")!!.text() to it.selectFirst("dd")!!.text() }
            .filterValues { it != "—" }

        val heading = document.selectFirst("main h1")!!

        return SManga(
            url = url,
            title = heading.text(),
            thumbnailUrl = series.image,
            description = series.description,
            genre = series.genre.joinToString(),
            author = info["Yazar"],
            artist = info["Çizer"],
            status = parseStatus(heading.previousElementSibling()?.text()),
        )
    }

    private fun parseStatus(badges: String?): SManga.Status {
        val text = badges?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "devam ediyor" in text -> SManga.Status.ONGOING
            "tamamlandı" in text -> SManga.Status.COMPLETED
            "ara verdi" in text -> SManga.Status.ON_HIATUS
            // "İptal" lowercases to a dotted i outside a Turkish locale.
            "ptal edildi" in text -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    // ============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.extractNextJs<ChapterPagesDto>()!!.images
            .sortedBy { it.position }
            .mapIndexed { index, image -> Page(index, imageUrl = image.url) }
    }

    // ============================== Filters ==============================

    override fun getFilterList(data: JsonElement?) = FilterList(SortFilter())

    private class SortFilter :
        Filter.Select<String>(
            "Sırala",
            SORTS.map { it.first }.toTypedArray(),
        ) {
        val value get() = SORTS[state].second
    }

    // ============================== Utilities ============================

    // Covers go through Next's image optimizer; its `url` parameter is the original upload.
    private fun coverUrl(img: Element): String? {
        val src = img.absUrl("src").toHttpUrl()
        val original = src.queryParameter("url") ?: return src.toString()
        return src.resolve(original)?.toString()
    }

    companion object {
        private val SORTS = listOf(
            "En popüler" to "populer",
            "En çok görüntülenen" to "goruntulenme",
            "En yüksek puanlı" to "puan",
            "En yeni eklenen" to "yeni",
            "Son güncellenen" to "guncel",
            "En çok takip edilen" to "takip",
            "Alfabetik (A-Z)" to "a-z",
            "Alfabetik (Z-A)" to "z-a",
        )
    }
}
