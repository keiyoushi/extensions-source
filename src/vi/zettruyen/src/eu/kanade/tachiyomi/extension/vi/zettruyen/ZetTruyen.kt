package eu.kanade.tachiyomi.extension.vi.zettruyen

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParseDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ZetTruyen : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(3)
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 1 }))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 0 }))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/tim-kiem-nang-cao".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("name", query)
            addQueryParameter("page", page.toString())

            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> setQueryParameter("sort", filter.toUriPart())
                    is StatusFilter -> setQueryParameter("status", filter.toUriPart())
                    is TypeFilter -> setQueryParameter("type", filter.toUriPart())
                    is ChapterFilter -> setQueryParameter("chapterRange", filter.toUriPart())
                    is GenreFilter -> {
                        val genres = filter.state
                            .filter { it.state }
                            .joinToString(",") { it.id }
                        setQueryParameter("genres", genres)
                    }
                    else -> {}
                }
            }
        }.build()

        return parseMangaPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun parseMangaPage(document: Document): MangasPage {
        val mangas = document.select("div.grid a[href*=/truyen-tranh/]").map { element ->
            SManga(
                url = element.absUrl("href").toStoredPath(),
                title = element.selectFirst("span.line-clamp-2")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, mangas.isNotEmpty())
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen-tranh") return null

        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val isDetailUrl = url.pathSegments.size == 2
        val isChapterUrl = url.pathSegments.size == 3 && url.pathSegments[2].startsWith("chuong-")
        if (!isDetailUrl && !isChapterUrl) return null

        val mangaPath = "/truyen-tranh/$slug"
        val document = client.get("$baseUrl$mangaPath", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaPath).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.substringAfterLast("/")
        val details = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
            .let { parseMangaDetails(it, manga.url) }
        val team = details.extraInfo.firstOrNull { it.label == "Nhóm dịch" }?.value
            ?: manga.extraInfo.firstOrNull { it.label == "Nhóm dịch" }?.value

        return SMangaUpdate(
            manga = details,
            chapters = { if (fetchChapters) fetchAllChapters(slug, team) else chapters },
        )
    }

    private suspend fun fetchAllChapters(slug: String, team: String?): List<SChapter> = coroutineScope {
        val firstPageResponse = fetchChapterPage(slug, 1)
        val firstPageData = firstPageResponse.data ?: return@coroutineScope emptyList()

        if (firstPageData.lastPage <= 1) {
            return@coroutineScope parseChapterList(firstPageData, slug, team)
        }

        val allChapters = parseChapterList(firstPageData, slug, team).toMutableList()

        val remainingChapters = (2..firstPageData.lastPage).map { page ->
            async {
                val response = fetchChapterPage(slug, page)
                response.data?.let { parseChapterList(it, slug, team) } ?: emptyList()
            }
        }.awaitAll().flatten()

        allChapters.addAll(remainingChapters)
        allChapters
    }

    private fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val title = document.selectFirst("h1")!!.text()
        val genres = document.getGenres()

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = document.getInfoValue("Tên khác")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals("Đang cập nhật", ignoreCase = true) && it != title }
                ?.distinct()
                .orEmpty(),
            thumbnailUrl = document.selectFirst("img[src*=/thumb/]")?.absUrl("src"),
            author = document.getInfoValue("Tác giả")?.takeUnless { it.equals("Đang cập nhật", ignoreCase = true) },
            status = parseStatus(document.getInfoValue("Trạng thái")),
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) }
                ?: comicTypeLanguage(document.getInfoValue("Loại")),
            contentRating = parseContentRating(document.getInfoValue("Độ tuổi")),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("p.comic-content")?.wholeText())
                .build(),
            genres = genres,
            rating = document.parseRating(),
            stats = SManga.Stats(
                views = document.getInfoValue("Lượt xem")?.parseCount(),
                followers = document.parseFollowers(),
            ),
            extraInfo = listOfNotNull(
                document.getInfoValue("Loại")?.let { SManga.ExtraInfo("Loại", it) },
                document.getInfoValue("Nhóm dịch")?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                document.getInfoValue("Tổng số chap")?.let { SManga.ExtraInfo("Tổng số chap", it) },
                document.getInfoValue("Ngày tạo")?.let { SManga.ExtraInfo("Ngày tạo", it) },
                document.getInfoValue("Cập nhật")?.let { SManga.ExtraInfo("Cập nhật", it) },
                document.getInfoValue("Độ tuổi")?.let { SManga.ExtraInfo("Độ tuổi", it) },
            ),
        )
    }

    private fun Document.getInfoValue(label: String): String? {
        val element = select("div, span, p").firstOrNull { it.ownText() == label }
            ?: return null
        return element.nextElementSibling()?.text()
    }

    private fun Document.parseRating(): SManga.Rating? {
        val value = selectFirst("p.text-rating")?.text()?.substringBefore('/')?.trim()?.toDoubleOrNull()
        val votes = select("script[type='application/ld+json']")
            .map { it.data() }
            .firstNotNullOfOrNull { RATING_COUNT_REGEX.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        return SManga.Rating.of(value, 5, votes)
    }

    private fun Document.parseFollowers(): Long? = select("p")
        .firstOrNull { it.text().startsWith("Đã theo dõi bởi") }
        ?.text()
        ?.parseCount()

    private fun parseContentRating(age: String?): SManga.ContentRating? {
        val number = AGE_REGEX.find(age.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return when {
            number >= 18 -> SManga.ContentRating.Adults
            number >= 16 -> SManga.ContentRating.Mature
            number >= 13 -> SManga.ContentRating.Teen
            else -> SManga.ContentRating.Everyone
        }
    }

    private fun Document.getGenres(): List<String> {
        val genreLabel = select("div, span").firstOrNull {
            it.ownText() == "Thể loại" && it.closest("header") == null
        } ?: return emptyList()
        return genreLabel.nextElementSibling()
            ?.select("a")
            ?.eachText()
            .orEmpty()
    }

    private fun parseStatus(status: String?): SManga.Status {
        val normalized = status?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "đang tiến hành" in normalized -> SManga.Status.ONGOING
            "hoàn thành" in normalized -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    private suspend fun fetchChapterPage(slug: String, page: Int): ChapterListResponse {
        val apiUrl = "$baseUrl/api/comics/$slug/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", "100")
            .addQueryParameter("order", "desc")
            .build()
        val apiHeaders = headersBuilder()
            .set("Accept", "application/json")
            .build()

        return client.get(apiUrl, apiHeaders, Fetch.XHR).parseAs<ChapterListResponse>()
    }

    private fun parseChapterList(data: ChapterData, slug: String, team: String?): List<SChapter> = data.chapters.map { chapter ->
        val chapterSlug = chapter.chapterSlug.replace("chapter-", "chuong-")
        SChapter(
            url = "/truyen-tranh/$slug/$chapterSlug",
            name = chapter.chapterName,
            number = chapter.chapterNum ?: Double.NaN,
            scanlators = listOfNotNull(team),
            dateUpload = chapter.updatedAt?.substringBefore('.')
                ?.let { dateFormat.tryParseDateTime(it, dateZone) }
                ?: 0L,
            stats = SChapter.Stats(views = chapter.view),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).use { response ->
        val document = response.asJsoup()
        document.select("div.center img").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }.ifEmpty {
            document.select("div.w-full.mx-auto.center img").mapIndexed { index, element ->
                Page(index, imageUrl = element.absUrl("src"))
            }
        }
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")

    companion object {
        private val AGE_REGEX = Regex("""(\d+)\+""")
        private val RATING_COUNT_REGEX = Regex(""""ratingCount"\s*:\s*(\d+)""")
    }
}
