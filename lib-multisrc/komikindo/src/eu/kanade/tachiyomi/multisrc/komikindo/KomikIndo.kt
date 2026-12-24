package eu.kanade.tachiyomi.multisrc.komikindo

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

abstract class KomikIndo : KeiSource() {

    protected open val mangaListPath = "daftar-manga"

    private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(12, 3.seconds)

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("order", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) { addQueryParameter("order", "update") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("title", query.trim())
        filters.filterIsInstance<UrlPartFilter>().forEach { it.addUrlParameter(this) }
    }

    private suspend fun getMangaList(page: Int, params: HttpUrl.Builder.() -> Unit): MangasPage {
        val pagePath = if (page > 1) "page/$page/" else ""
        val url = "$baseUrl/$mangaListPath/$pagePath".toHttpUrl().newBuilder().apply(params).build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("div.animepost, article.k3-card").map { it.toSManga("div.animposx > a, h3 > a", ".tt, h3") }
        return MangasPage(mangas, document.selectFirst("a.next.page-numbers") != null)
    }

    private fun Element.toSManga(link: String, title: String = link) = SManga(
        url = getUrlWithoutDomain(selectFirst(link)!!.absUrl("href")),
        title = selectFirst(title)!!.text(),
        thumbnailUrl = selectFirst("img")?.coverUrl(),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "komik") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val manga = SManga(url = "/komik/$slug/", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getSeriesPage(manga)
        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document))
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getSeriesPage(manga)
        .select(".miripmanga li")
        .map { it.toSManga(".leftseries a") }

    private suspend fun getSeriesPage(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    private fun parseDetails(document: Document, url: String): SManga {
        val links = document.select(".ks-facts .name a").map { SManga.ExternalLink(it.text(), it.absUrl("href")) }
        val age = document.select(".ks-date").text()
        return SManga(
            url = url,
            title = document.selectFirst("h1.entry-title")!!.text().removePrefix("Komik").trim(),
            altTitles = document.info("Judul Alternatif")?.split(", ").orEmpty(),
            thumbnailUrl = document.selectFirst(".thumb img, .ks-cover img")?.coverUrl(),
            author = document.info("Author", "Pengarang"),
            artist = document.info("Artis", "Ilustrator"),
            status = parseStatus(document.info("Status")),
            originalLanguage = when (document.info("Jenis Komik")) {
                "Manga" -> "ja"
                "Manhwa" -> "ko"
                "Manhua" -> "zh"
                else -> null
            },
            contentRating = when {
                "18 Tahun" in age -> SManga.ContentRating.Adults
                "Semua umur" in age -> SManga.ContentRating.Everyone
                else -> null
            },
            rating = document.selectFirst("[itemprop=ratingValue], .ks-kicker strong")?.let(::parseRating),
            description = MarkdownDescription.Builder()
                .description(document.select("div.desc > .entry-content-single p").text().substringAfter("bercerita tentang "))
                .description(document.select("#sinopsis > p").text())
                .build(),
            genres = document.select(".genre-info a, .ks-genres a, span:has(> b:matchesOwn(^(Grafis|Tema|Konten|Jenis Komik):)) a")
                .map { it.text() },
            externalLinks = links,
            extraInfo = listOf(
                SManga.ExtraInfo("Rilis", document.info("Rilis")),
                SManga.ExtraInfo("Serialisasi", document.info("Serialisasi")),
            ),
            trackers = parseTrackers(links.mapNotNull { it.url?.toHttpUrlOrNull() }),
            // "481 rb orang", "1.9 jt orang"
            stats = SManga.Stats(views = document.info("Jumlah Pembaca")?.replace("rb", "K")?.replace("jt", "M")?.parseCount()),
            // Webtoons are said to read left to right
            readingMode = SManga.ReadingMode.RightToLeft.takeIf { "dari kanan ke kiri" in document.select(".ks-direction").text() },
        )
    }

    private fun Document.info(vararg labels: String) = labels.firstNotNullOfOrNull { selectFirst(":is(.spe, .ks-facts) > span:has(> b:containsOwn($it))") }
        ?.text()?.substringAfter(':')?.trim()?.ifEmpty { null }

    private fun parseStatus(status: String?): SManga.Status {
        val s = status?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "berjalan" in s || "ongoing" in s -> SManga.Status.ONGOING
            "tamat" in s || "completed" in s -> SManga.Status.COMPLETED
            "hiatus" in s -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseRating(element: Element): SManga.Rating? {
        val value = element.text().toDoubleOrNull()
        // "101 orang"
        val votes = element.attr("title").substringBefore(' ').toIntOrNull()
        // A series nobody rated shows a 7
        return if (value == 7.0 && votes == null) null else SManga.Rating.of(value, max = 10, votes = votes)
    }

    private fun parseTrackers(links: List<HttpUrl>): SManga.Trackers {
        fun id(site: String) = links.firstOrNull { it.host.removePrefix("www.") == site }?.pathSegments?.getOrNull(1)
        return SManga.Trackers(
            aniList = id("anilist.co"),
            // Some are slugs
            kitsu = id("kitsu.io")?.takeIf { it.toIntOrNull() != null },
            mangaUpdates = id("mangaupdates.com")?.toLongOrNull(36)?.toString(),
            myAnimeList = id("myanimelist.net"),
            animePlanet = id("anime-planet.com"),
        )
    }

    private fun parseChapters(document: Document) = document.select("#chapter_list li").map { element ->
        val link = element.selectFirst(".lchx a")!!
        // "UP", on the chapters of the day
        link.select("small").remove()
        SChapter(
            url = getUrlWithoutDomain(link.absUrl("href")),
            name = link.text(),
            number = link.selectFirst("chapter")?.text()?.toDoubleOrNull() ?: Double.NaN,
            dateUpload = element.selectFirst(".dt a")?.text()?.let(::parseChapterDate) ?: 0L,
        )
    }

    private fun parseChapterDate(date: String): Long {
        if ("lalu" !in date) return dateFormat.tryParseDate(date, ZoneId.of("Asia/Jakarta"))
        val value = date.substringBefore(' ').toLongOrNull() ?: return 0L
        val now = ZonedDateTime.now()
        val uploaded = when {
            "detik" in date -> now.minusSeconds(value)
            "menit" in date -> now.minusMinutes(value)
            "jam" in date -> now.minusHours(value)
            "hari" in date -> now.minusDays(value)
            "minggu" in date -> now.minusWeeks(value)
            "bulan" in date -> now.minusMonths(value)
            "tahun" in date -> now.minusYears(value)
            else -> return 0L
        }
        return uploaded.toInstant().toEpochMilli()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("div:has(> img[alt*=Chapter]) > img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.imgAttr()) }

    private fun Element.imgAttr(): String = if (hasAttr("data-lazy-src")) absUrl("data-lazy-src") else absUrl("src")

    // Covers come resized: "Komik-Eleceed.png?resize=214,315", "komik-magic-emperor-197x319.jpg"
    private fun Element.coverUrl() = imgAttr().substringBefore("?").replace(COVER_SIZE, "")

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/$mangaListPath/", Fetch.DOCUMENT).asJsoup()
        .select("form.filters div.filter.dropdown")
        .mapNotNull { group ->
            val param = group.selectFirst("input")?.attr("name") ?: return@mapNotNull null
            val options = group.select("li:has(> input)").map { it.text() to it.selectFirst("input")!!.attr("value") }
            FilterGroup(group.selectFirst("button")!!.ownText(), param, options)
        }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        data?.parseAs<List<FilterGroup>>().orEmpty().map {
            if (it.param.endsWith("[]")) CheckBoxGroup(it.name, it.options, it.param) else SelectFilter(it.name, it.options, it.param)
        },
    )

    companion object {
        private val COVER_SIZE = Regex("""-(?:236x\d+|\d+x319)(?=\.\w+$)""")
    }
}
