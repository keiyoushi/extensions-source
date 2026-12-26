package eu.kanade.tachiyomi.extension.vi.lorangeteam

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
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class LorangeTeam : KeiSource() {

    // The home page's "recently updated" series are the ones last opened by anyone
    override val supportsLatest = false

    override val supportsFilterFetching = true

    // The catalogue has no sort option: it is always in alphabetical order
    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/truyen".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            filters.filterIsInstance<QueryFilter>().forEach { filter ->
                filter.value?.let { addQueryParameter(filter.param, it) }
            }
            addQueryParameter("page", page.toString())
        }.build()
        return getMangaList(url)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        // The catalogue with its filters, and genre pages, list series like the search does
        val isList = segments == listOf("truyen") || (segments.size == 2 && segments[0] == "the-loai")
        if (!url.isSiteUrl() || !isList) return super.getMangasByUrl(url, page)
        val listUrl = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments(segments.joinToString("/"))
            .encodedQuery(url.encodedQuery)
            .setQueryParameter("page", page.toString())
            .build()
        return getMangaList(listUrl)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (!url.isSiteUrl() || segments.size < 2 || segments[0] != "truyen") return null
        val mangaUrl = "/truyen/${segments[1]}"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return document.toSManga(mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) {
            client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) document.toSManga(manga.url) else manga
            },
            chapters = {
                if (fetchChapters && document != null) document.toSChapters() else chapters
            },
        )
    }

    private fun Document.infoValue(label: String): String? = select("main span.font-semibold")
        .firstOrNull { it.text() == "$label:" }
        ?.parent()
        ?.text()
        ?.removePrefix("$label:")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("main img[alt^=Page]")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("src")) }

    // The novel genre only holds novels, which are left out
    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/truyen", Fetch.DOCUMENT).asJsoup()
        .select("select[name=genre] option")
        .mapNotNull { option ->
            val slug = option.attrOrNull("value")?.takeIf { it != "novel" } ?: return@mapNotNull null
            option.textOrNull()?.let { it to slug }
        }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<Pair<String, String>>>())

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("a.manga-card").mapNotNull { it.toSManga() }
        // The next link drops the filters, but the last page has none
        return MangasPage(mangas, document.selectFirst("a[rel=next]") != null)
    }

    // Novels are text, with no chapters on the site
    private fun Element.toSManga(): SManga? {
        if (selectFirst("h3 + p")?.text() == "novel") return null
        return SManga(
            url = absUrl("href").toHttpUrlOrNull()?.encodedPath ?: absUrl("href"),
            title = selectFirst("h3")!!.text(),
            thumbnailUrl = selectFirst("img")?.absUrl("src"),
        )
    }

    private fun Document.toSManga(mangaUrl: String): SManga {
        val genres = select("span:containsOwn(Thể loại) + div a.tag-pill")
            .mapNotNull { it.textOrNull() }
            .distinct()
        val rating = infoValue("Đánh giá")?.let { text ->
            ratingRegex.find(text)?.groupValues?.let { values ->
                val score = values[1].replace(',', '.').toDoubleOrNull()
                val votes = values[2].parseCount()
                if (score != null && score > 0 && (votes ?: 0) > 0) {
                    SManga.Rating.of(score, 5, votes)
                } else {
                    null
                }
            }
        }
        return SManga(
            url = mangaUrl,
            title = selectFirst("main h1")!!.text(),
            thumbnailUrl = selectFirst("main img")?.absUrl("src"),
            genres = genres,
            originalLanguage = comicTypeLanguage(infoValue("Loại truyện")),
            contentRating = if (genres.any { it in adultGenres }) SManga.ContentRating.Adults else null,
            stats = SManga.Stats(views = infoValue("Lượt xem")?.parseCount()),
            rating = rating,
            extraInfo = listOfNotNull(
                infoValue("Xuất bản")?.takeIf { it != "N/A" }?.let { SManga.ExtraInfo("Xuất bản", it) },
            ),
            status = when (selectFirst("span:containsOwn(Trạng thái) + span")?.text()?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .description(selectFirst("section:has(h2:contains(Nội dung)) > p"))
                .build(),
        )
    }

    private val ratingRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*\(\s*([0-9.,]+)\s*bình chọn\)""")
    private val adultGenres = setOf("Adult", "Smut", "18+", "19+", "Hentai")

    private fun Document.toSChapters(): List<SChapter> = select("section:has(h2:contains(Danh sách chương)) a[href*=/chuong/]").map { link ->
        val chapterName = link.selectFirst("span.font-semibold")!!.text()
        SChapter(
            url = link.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: link.absUrl("href"),
            name = chapterName,
            number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
            dateUpload = parseRelativeDate(link.selectFirst("span.text-xs")?.text()),
        )
    }

    private val chapterNumberRegex = Regex("""(?i)(?:chap|chương|chuong|chapter)\s*([0-9]+(?:\.[0-9]+)?)""")

    // The site only says how long ago a chapter came out, such as "1 year ago"
    private fun parseRelativeDate(text: String?): Long {
        val match = text?.let { RELATIVE_DATE.matchEntire(it) } ?: return 0L
        val amount = match.groupValues[1].toInt()
        val duration = when (match.groupValues[2]) {
            "second" -> amount.seconds
            "minute" -> amount.minutes
            "hour" -> amount.hours
            "day" -> amount.days
            "week" -> (amount * 7).days
            "month" -> (amount * 30).days
            else -> (amount * 365).days
        }
        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    private fun HttpUrl.isSiteUrl() = host.removePrefix("www.") == baseUrl.toHttpUrl().host.removePrefix("www.")

    companion object {
        private val RELATIVE_DATE = Regex("""(\d+) (second|minute|hour|day|week|month|year)s? ago""")
    }
}
