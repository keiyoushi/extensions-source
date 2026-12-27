package eu.kanade.tachiyomi.extension.vi.otakusic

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
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Otakusic : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    private val apiHeaders: Headers
        get() = headersBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .set("Accept", "application/json")
            .build()

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = searchUrl(page)
            .addQueryParameter("sort", "views")
            .build()
        return parseMangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = searchUrl(page)
            .addQueryParameter("sort", "updated")
            .build()
        return parseMangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = searchUrl(page).apply {
            if (query.isNotEmpty()) addQueryParameter("q", query)

            filters.firstInstanceOrNull<StatusFilter>()
                ?.toUriPart()
                ?.let { addQueryParameter("status", it) }
            filters.firstInstanceOrNull<GenreFilter>()
                ?.toUriPart()
                ?.let { addQueryParameter("category", it) }
            addQueryParameter(
                "sort",
                filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "updated",
            )
        }.build()

        return parseMangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun searchUrl(page: Int) = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
        .addQueryParameter("page", page.toString())

    private fun parseMangaListPage(document: Document): MangasPage {
        val mangaList = document.select("a[href*=/chi-tiet/]")
            .mapNotNull(::parseMangaCard)
            .distinctBy { it.url }

        val hasNextPage = document.selectFirst("a.pagination-btn:contains(Sau)") != null
        return MangasPage(mangaList, hasNextPage)
    }

    private fun parseMangaCard(element: Element): SManga? {
        val image = element.selectFirst("img") ?: return null
        val title = image.attr("alt").ifEmpty { image.attr("title") }.ifEmpty { return null }
        val href = element.absUrl("href")

        return SManga(
            url = href.toHttpUrlOrNull()?.encodedPath ?: href,
            title = title,
            thumbnailUrl = image.absUrl("src"),
        )
    }

    // =============================== Details ==============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val slug = when (url.pathSegments.firstOrNull()) {
            "chi-tiet" -> url.pathSegments.getOrNull(1)
            "doc-truyen" -> url.pathSegments.getOrNull(1)
            else -> null
        } ?: return null

        val mangaUrl = "/chi-tiet/$slug"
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
            manga = parseMangaDetails(document, manga.url),
            chapters = { if (fetchChapters) loadChapterList(manga, document.scanlators()) else chapters },
        )
    }

    private suspend fun Document.scanlators(): List<String> {
        val names = select("a[href*='/dich-gia/'] .font-black, a.font-black[href*='/dich-gia/']")
            .mapNotNull { it.text().takeIf(String::isNotEmpty) }
            .distinct()
        if (names.isNotEmpty()) return names

        val translatorId = translatorIdRegex.find(html())?.groupValues?.get(1) ?: return emptyList()
        return listOf(fetchTranslatorName(translatorId))
    }

    private suspend fun fetchTranslatorName(id: String): String = client.get("$baseUrl/api/v1/user/translator/$id", apiHeaders, Fetch.XHR)
        .parseAs<TranslatorResponse>().data.fullname

    private suspend fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val title = document.selectFirst("h1")!!.text()
        val genres = document.select("div.flex.flex-wrap.gap-2 a")
            .map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()
        val altTitles = document.selectFirst(".otk-hero-title + a + h2, h1.otk-hero-title ~ h2")?.text()
            ?.removePrefix("(")
            ?.removeSuffix(")")
            ?.split('/')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            ?.distinct()
            .orEmpty()
        val score = document.selectFirst(".otk-hero-author-stat:has(.otk-star-row) > span:first-child")
            ?.text()
            ?.replace(',', '.')
            ?.toDoubleOrNull()
        val votes = document.selectFirst("a.otk-hero-stat-pill:contains(đánh giá)")?.text()?.parseCount()

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = document.selectFirst("img[alt]")?.absUrl("src"),
            author = document.select("h2:contains(Tác giả) + div a, h2:contains(Tác giả) ~ a")
                .joinToString { it.text() }
                .ifEmpty {
                    document.selectFirst("h2:contains(Tác giả)")
                        ?.parent()
                        ?.ownText()
                        ?.replace(":", "")
                        ?.takeIf { it.isNotEmpty() && it != "Đang cập nhật" }
                },
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it in adultGenres }) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#description")?.text())
                .build(),
            rating = if (score != null && score > 0 && (votes ?: 0) > 0) SManga.Rating.of(score, 5, votes) else null,
            stats = SManga.Stats(
                views = document.selectFirst(".otk-hero-author-stat:has(i.fa-eye)")?.text()?.parseCount(),
            ),
            extraInfo = listOfNotNull(
                document.selectFirst(".otk-hero-author-stat:has(i.fa-book)")?.text()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { SManga.ExtraInfo("Số chương", it) },
                SManga.ExtraInfo("Nhóm dịch", document.scanlators()),
            ),
            status = when {
                document.selectFirst("a[href*='status=ongoing']") != null -> SManga.Status.ONGOING
                document.selectFirst("a[href*='status=completed']") != null -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
        )
    }

    private val adultGenres = setOf("18+", "Adult", "Smut", "Hentai", "NSFW")
    private val translatorIdRegex = Regex("""teamCard\((\d+)\)""")

    // ============================== Chapters ==============================

    private suspend fun loadChapterList(manga: SManga, scanlators: List<String>): List<SChapter> {
        val slug = getMangaUrl(manga).toHttpUrl().pathSegments.getOrNull(1) ?: return emptyList()
        val chapters = client.get("$baseUrl/api/v1/manga/chapters/$slug", apiHeaders, Fetch.XHR)
            .parseAs<ChaptersResponse>().data

        return chapters
            .filter { it.status != "inactive" }
            .map { dto ->
                val numberText = dto.chapterName.content.trim()
                val name = buildString {
                    append("Chương ", numberText)
                    dto.chapterTitle?.takeIf { it.isNotBlank() }?.let { append(": ", it.trim()) }
                }
                val chapterUrl = "$chapterUrlPrefix$slug/${dto.chapterOriginalSlug}/${dto.chapterSlug}"
                SChapter(
                    url = chapterUrl,
                    name = name,
                    number = chapterNumberRegex.find(numberText)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
                    scanlators = scanlators,
                    dateUpload = dateFormat.tryParseDateTime(dto.publicAt ?: dto.updatedAt, dateZone),
                    contentAccess = if (dto.isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
                )
            }
    }

    private val chapterNumberRegex = Regex("""^([0-9]+(?:\.[0-9]+)?)""")

    override fun getChapterUrl(chapter: SChapter): String {
        val parts = chapterPathSegments(chapter)
        return "$baseUrl/doc-truyen/${parts[0]}/${parts[2]}"
    }

    private fun chapterPathSegments(chapter: SChapter) = "$baseUrl${chapter.url}".toHttpUrl().pathSegments.drop(2)

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val parts = chapterPathSegments(chapter)
        val mangaSlug = parts[0]
        val chapterOriginalSlug = parts[1]
        val chapters = client.get("$baseUrl/api/v1/manga/chapters/$mangaSlug", apiHeaders, Fetch.XHR)
            .parseAs<ChaptersResponse>().data
        val chapterDto = chapters.firstOrNull { it.chapterOriginalSlug == chapterOriginalSlug }
            ?: return emptyList()
        val apiUrl = chapterDto.apiUrl ?: return emptyList()

        return if (apiUrl.toHttpUrlOrNull() != null) {
            val pageData = client.get(apiUrl, Fetch.XHR).parseAs<ChapterPagesResponse>().data
            pageData.item.chapterImages
                .sortedBy { it.page }
                .mapIndexed { index, image ->
                    val imageUrl = "${pageData.domainCdn}/${pageData.item.chapterPath}/${image.file}"
                    Page(index, imageUrl = imageUrl)
                }
        } else {
            apiUrl.parseAs<List<String>>().mapIndexed { index, filename ->
                val imageUrl = "$imgBaseUrl/manga/uploads/chapter/$mangaSlug/$chapterOriginalSlug/$filename"
                Page(index, imageUrl = imageUrl)
            }
        }
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-kiem", Fetch.DOCUMENT).asJsoup()
        .select("input[name=category]")
        .mapNotNull { input ->
            val value = input.attr("value").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = input.parent()?.text()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GenreOption(name, value)
        }
        .distinctBy { it.value }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    // =============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val heading = document.select("h2")
            .firstOrNull { it.text().equals("Có thể bạn sẽ thích", ignoreCase = true) }
            ?: return emptyList()
        val section = heading.parent()?.parent() ?: return emptyList()

        return section.select("a[href*=/chi-tiet/]")
            .mapNotNull(::parseMangaCard)
            .distinctBy { it.url }
    }

    private val imgBaseUrl get() = baseUrl.replace("://", "://img.")
    private val chapterUrlPrefix = "/api/chapter/"
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
}
