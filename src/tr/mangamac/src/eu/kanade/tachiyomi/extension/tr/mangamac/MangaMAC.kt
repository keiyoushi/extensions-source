package eu.kanade.tachiyomi.extension.tr.mangamac

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.webshield.answerWebShield
import keiyoushi.network.Fetch
import keiyoushi.network.get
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
import keiyoushi.utils.parseCount
import keiyoushi.utils.selectLast
import keiyoushi.utils.textOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaMAC : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = answerWebShield("Sitenin bot kontrolü geçilemedi") { client }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getCatalog(page, sort = "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCatalog(page, sort = "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getCatalog(
        page,
        sort = (filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()).toUriPart(),
        catalogs = (filters.firstInstanceOrNull<TypeFilter>() ?: TypeFilter()).catalogs(),
        query = query.trim(),
        genre = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart().orEmpty(),
        status = filters.firstInstanceOrNull<StatusFilter>()?.toUriPart().orEmpty(),
    )

    // The site keeps manga and webtoons in two catalogs with the same filters: each page lists both, manga first.
    private suspend fun getCatalog(
        page: Int,
        sort: String,
        catalogs: List<String> = TypeFilter().catalogs(),
        query: String = "",
        genre: String = "",
        status: String = "",
    ): MangasPage = coroutineScope {
        val documents = catalogs.map { catalog ->
            async {
                val url = "$baseUrl/$catalog".toHttpUrl().newBuilder().apply {
                    if (query.isNotEmpty()) addQueryParameter("search", query)
                    if (genre.isNotEmpty()) addQueryParameter("genre", genre)
                    if (status.isNotEmpty()) addQueryParameter("status", status)
                    addQueryParameter("sort", sort)
                    addQueryParameter("page", page.toString())
                }.build()
                client.get(url, Fetch.DOCUMENT).asJsoup()
            }
        }.awaitAll()

        MangasPage(
            documents.flatMap { document -> document.select("article.bw-card, article.result-card").map { it.toSManga() } },
            documents.any { it.selectFirst(".bw-pagination .fa-chevron-right, .pagination .fa-chevron-right") != null },
        )
    }

    private fun Element.toSManga(): SManga {
        val link = selectFirst("h3 a")!!
        return SManga(
            url = getUrlWithoutDomain(link.absUrl("href")),
            title = link.text(),
            thumbnailUrl = selectFirst("img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val slug = segments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val path = when (segments[0]) {
            "manga", "webtoon" -> "/${segments[0]}/$slug"
            // Chapter links are /oku/<slug>/bolum-1, or /oku/<slug>-bolum-1 in the site's own lists.
            "oku" -> "/manga/" + if (segments.size > 2) slug else slug.substringBeforeLast("-bolum-")
            "oku-webtoon" -> "/webtoon/$slug"
            else -> return null
        }
        return getMangaUpdate(SManga(url = path, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.parseDetails(manga.url), document.parseChapters())
    }

    private fun Document.parseDetails(url: String): SManga {
        // The heart counts the likes of a manga, but the favorites of a webtoon.
        val isWebtoon = url.startsWith("/webtoon/")
        val hearts = statCount("fa-heart")

        return SManga(
            url = url,
            title = selectFirst("h1.manga-title-minimal")!!.text(),
            thumbnailUrl = selectFirst(".manga-cover-minimal img")?.absUrl("src"),
            artist = metaItem("fa-palette"),
            author = metaItem("fa-pen"),
            status = parseStatus(metaItem("fa-info-circle")),
            rating = parseRating(),
            description = MarkdownDescription.Builder()
                .description(selectFirst(".manga-description-minimal"))
                .build(),
            genres = select(".manga-genres-minimal a").map { it.text() },
            extraInfo = listOf(SManga.ExtraInfo("Kaynak", selectFirst(".manga-source-box .source-name")?.text())),
            stats = SManga.Stats(
                views = statCount("fa-eye"),
                likes = hearts.takeUnless { isWebtoon },
                followers = if (isWebtoon) hearts else statCount("fa-star"),
            ),
        )
    }

    private fun Document.statCount(icon: String) = selectFirst(".stat-value-minimal:has(i.$icon)")?.text()?.parseCount()

    // The favorites of a manga have a star too: the rating is the last one.
    private fun Document.parseRating(): SManga.Rating? {
        val card = selectLast(".stat-card-minimal:has(i.fa-star)") ?: return null
        val votes = card.selectFirst(".stat-label-minimal")!!.text().parseCount()?.takeIf { it > 0 } ?: return null
        return SManga.Rating.of(card.selectFirst(".stat-value-minimal")!!.text().toDouble(), max = 5, votes = votes)
    }

    private fun Document.metaItem(icon: String) = selectFirst(".manga-meta-item:has(i.$icon)")?.textOrNull()

    // Manga pages show the status in the site's interface language (English or Turkish), webtoon pages in Turkish.
    private fun parseStatus(status: String?): SManga.Status {
        val text = status?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "ongoing" in text || "devam" in text -> SManga.Status.ONGOING
            "completed" in text || "tamamlan" in text -> SManga.Status.COMPLETED
            "hiatus" in text || text.startsWith("ara") -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    // The site lists chapters from the first to the last.
    private fun Document.parseChapters() = select("#chaptersList a.chapter-item-minimal").map { element ->
        SChapter(
            url = getUrlWithoutDomain(element.absUrl("href")),
            name = element.selectFirst("h4")!!.text(),
            dateUpload = dateFormat.tryParseDate(element.selectFirst(".chapter-meta-minimal span:has(.fa-calendar)")?.text()),
            stats = SChapter.Stats(views = element.selectFirst(".chapter-meta-minimal span:has(.fa-eye)")?.text()?.parseCount()),
        )
    }.reversed()

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".pages-container .reader-page img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("src")) }

    override fun getFilterList(data: JsonElement?) = FilterList(
        TypeFilter(),
        GenreFilter(),
        StatusFilter(),
        SortFilter(),
    )

    companion object {
        private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT).withZone(ZoneId.of("Europe/Istanbul"))
    }
}
