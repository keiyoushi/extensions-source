package eu.kanade.tachiyomi.extension.th.bullymanga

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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class BullyManga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    // ========================= Popular =========================
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/", Fetch.DOCUMENT).asJsoup()
        return MangasPage(parsePopular(document), hasNextPage = false)
    }

    // ========================= Latest =========================
    override suspend fun getLatestMangaList(page: Int): MangasPage = client.get("$baseUrl/genres/all/$page", Fetch.DOCUMENT).asJsoup().parseMangaList()

    // ========================= Search =========================
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("keyword", query)
                .addQueryParameter("page", page.toString())
                .build()
            return client.get(url, Fetch.DOCUMENT).asJsoup().parseMangaList()
        }

        val genre = filters.firstInstance<GenreFilter>().selected
        return client.get("$baseUrl/genres/${genre.slug}/$page", Fetch.DOCUMENT).asJsoup().parseMangaList()
    }

    // ========================= Filters =========================
    override fun getFilterList(data: JsonElement?): FilterList = FilterList(GenreFilter())

    // ========================= URL =========================
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        // chapter URLs point at the same series, strip the "-epNNNN" suffix
        val path = CHAPTER_PATH_REGEX.find(url.encodedPath)?.groupValues?.get(1) ?: url.encodedPath
        val document = client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(".d-cover img") == null) return null

        return document.parseDetails(
            SManga.create().apply {
                this.url = path
                initialized = true
            },
        )
    }

    // ========================= Details =========================
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        // details and chapters come from the same page, so parse both regardless of the flags
        return SMangaUpdate(
            manga = document.parseDetails(manga),
            chapters = document.parseChapters(),
        )
    }

    // ========================= Pages =========================
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // the reader's <img> tags only hold a placeholder, the real list is in the flight payload
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
            .extractNextJs<ReaderDto> { it is JsonObject && "images" in it && "latestHref" in it }!!

        return reader.images.mapIndexed { index, path -> Page(index, imageUrl = baseUrl + path) }
    }

    // ========================= Parsers =========================
    private fun parsePopular(document: Document): List<SManga> = document.select("#rail-pop .card").mapNotNull { it.toSManga() }

    private fun Document.parseMangaList(): MangasPage = MangasPage(
        select("article.card").mapNotNull { it.toSManga() },
        hasNextPage = selectFirst("nav.pager .pager__cur + a[href]") != null,
    )

    private fun Element.toSManga(): SManga? {
        val link = selectFirst("h3.card__title a") ?: return null
        val path = link.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return null

        return SManga.create().apply {
            url = path
            title = link.text()
            // lazy covers carry a placeholder in src and the real one in data-src
            thumbnailUrl = selectFirst(".card__cover img")?.let { it.absUrl("data-src").ifEmpty { it.absUrl("src") } }
        }
    }

    private fun Document.parseDetails(manga: SManga): SManga = manga.apply {
        val dto = selectFirst("script[type=application/ld+json]")?.data()?.parseAs<SeriesDto>()

        title = dto?.name ?: title
        description = dto?.description
        thumbnailUrl = selectFirst(".d-cover img")?.absUrl("src") ?: dto?.image
        genres = listOfNotNull(
            selectFirst("a.d-type")?.text(),
            selectFirst("dl.facts div:has(dt:containsOwn(แนว)) dd")?.text(),
        )
        originalLanguage = when (selectFirst("a.d-type")?.text()) {
            "มังงะ" -> "ja"
            "มังงะเกาหลี" -> "ko"
            "มังงะจีน" -> "zh"
            else -> null
        }
    }

    // #ch-list holds the newest episodes newest first, details.ch-rest the rest oldest first
    private fun Document.parseChapters(): List<SChapter> = (select("#ch-list a.ch") + select("details.ch-rest a[href]").reversed()).mapNotNull { element ->
        val path = element.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null
        val name = (element.selectFirst(".ch__no")?.ownText() ?: element.text()).trim()

        SChapter.create().apply {
            url = path
            this.name = name
            number = CHAPTER_NUMBER_REGEX.find(name)?.value?.toDoubleOrNull() ?: Double.NaN
        }
    }

    companion object {
        private val CHAPTER_PATH_REGEX = Regex("""^(/.+)-ep\d+$""")
        private val CHAPTER_NUMBER_REGEX = Regex("""\d+(?:\.\d+)?""")
    }
}
