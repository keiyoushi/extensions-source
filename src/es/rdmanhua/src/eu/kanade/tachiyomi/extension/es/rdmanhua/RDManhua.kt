package eu.kanade.tachiyomi.extension.es.rdmanhua

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

@Source
abstract class RDManhua : KeiSource() {

    // What the site saves once the visitor of its adult section gives an age
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addCookie("lectorfenix_age_verified" to "1")

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val section = filters.firstInstanceOrNull<SectionFilter>()?.path ?: "manga"
        val url = "$baseUrl/$section".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select("[id$=catalog-results] .group")
                .filterNot { "novela" in it.select(".glass-pill").eachText() }
                .map(::mangaFromElement),
            hasNextPage = document.selectFirst("[id$=catalog-results] nav a:contains(Siguiente)") != null,
        )
    }

    private fun mangaFromElement(card: Element): SManga {
        val link = card.selectFirst("a.line-clamp-2")!!
        return SManga(
            url = link.attr("href").substringAfterLast('/'),
            title = link.text(),
            thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(manga, document)) { if (fetchChapters) getChapters(manga, document) else chapters }
    }

    private fun parseDetails(manga: SManga, document: Document): SManga {
        val title = document.selectFirst("main h1")!!
        val tags = title.previousElementSibling()!!.children()
        val facts = title.nextElementSibling()!!.children()
        val type = tags.select(".text-cyan-200").textOrNull()?.replaceFirstChar(Char::uppercase)
        val cover = document.selectFirst("main section div > img")?.absUrl("src")
        return SManga(
            url = manga.url,
            title = title.text(),
            thumbnailUrl = cover,
            // The cover again when the series has no banner
            banner = document.selectFirst("main section > img")?.absUrl("src").takeIf { it != cover },
            author = facts.select(":has(.text-zinc-400)").textOrNull(),
            status = parseStatus(tags.eachText()),
            originalLanguage = comicTypeLanguage(type),
            contentRating = if ("+18" in tags.eachText()) SManga.ContentRating.Adults else null,
            rating = tags.select(".text-amber-300").textOrNull()?.let {
                SManga.Rating.of(it.substringBefore(" (").toDoubleOrNull(), max = 5, votes = it.substringAfter('(').substringBefore(')').toIntOrNull())
            },
            // The site escapes the text twice
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#manga-synopsis")?.let { Parser.unescapeEntities(it.text(), false) })
                .build(),
            genres = listOfNotNull(type) + document.select("main a[href^=/manga?genre=]").eachText(),
            stats = SManga.Stats(
                views = facts.select(":contains(vistas)").textOrNull()?.parseCount(),
                likes = document.selectFirst("#like-btn")?.attr("data-count")?.toLongOrNull(),
                followers = document.selectFirst("#follow-btn")?.attr("data-count")?.toLongOrNull(),
            ),
        )
    }

    private fun parseStatus(tags: List<String>) = when {
        "En emisión" in tags -> SManga.Status.ONGOING
        "Finalizado" in tags -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    private suspend fun getChapters(manga: SManga, firstPage: Document): List<SChapter> = coroutineScope {
        val lastPage = firstPage.select("[data-ch-page]").maxOfOrNull { it.attr("data-ch-page").toInt() } ?: 1
        val mangaUrl = getMangaUrl(manga)
        val others = (2..lastPage)
            .map { async { client.get("$mangaUrl?ch_page=$it", Fetch.XHR.from(mangaUrl)).asJsoup() } }
            .awaitAll()
        (listOf(firstPage) + others)
            .flatMap { it.select("[data-chapter-card]") }
            .map { chapterFromElement(it, manga.url) }
    }

    private fun chapterFromElement(card: Element, mangaSlug: String) = SChapter(
        url = card.selectFirst("a")!!.attr("href").substringAfterLast('/'),
        // The title only repeats the number when the chapter has none of its own
        name = card.selectFirst("p")!!.text().split(" \u2014 ").distinct().joinToString(": "),
        number = card.attr("data-chapter-num").toDouble(),
        dateUpload = parseDate(card.select("span").eachText()),
        memo = buildJsonObject { put("manga", mangaSlug) },
    )

    private fun parseDate(facts: List<String>): Long {
        val (count, unit) = facts.firstNotNullOfOrNull(AGE::matchEntire)?.destructured ?: return 0
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        return when (unit) {
            "min" -> now.minusMinutes(count.toLong())
            "h" -> now.minusHours(count.toLong())
            else -> now.truncatedTo(ChronoUnit.DAYS).minusDays(count.toLong())
        }.toInstant().toEpochMilli()
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/manga/${chapter.memo.getString("manga")}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("img.reader-page-img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("data-src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/manga", Fetch.DOCUMENT).asJsoup()
        .select("input[name=genres]")
        .associate { it.parent()!!.text() to it.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SectionFilter(),
            SortFilter(),
            TypeFilter(),
            data?.parseAs<Map<String, String>>()?.let(::GenreFilter),
        ),
    )

    companion object {
        private val AGE = Regex("""Hace (\d+) (min|h|d)""")
    }
}
