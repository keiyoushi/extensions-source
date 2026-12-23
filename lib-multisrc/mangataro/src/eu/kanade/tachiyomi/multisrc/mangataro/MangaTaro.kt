package eu.kanade.tachiyomi.multisrc.mangataro

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import okio.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

abstract class MangaTaro : KeiSource() {

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "it", "pt-BR"),
        classLoader = this::class.java.classLoader!!,
    )

    override suspend fun getPopularMangaList(page: Int) = browseManga(page, "", SortFilter.popular)

    override suspend fun getLatestMangaList(page: Int) = browseManga(page, "", SortFilter.latest)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (
        query.isNotBlank() &&
        filters.firstInstanceOrNull<SearchWithFilters>()?.state == false
    ) {
        MangasPage(searchTitles(query).map { it.toSManga() }, hasNextPage = false)
    } else {
        browseManga(page, query, filters)
    }

    protected suspend fun searchTitles(query: String): List<SearchManga> {
        val body = SearchQueryPayload(limit = MAX_SEARCH_RESULTS, query = query.trim()).toJsonRequestBody()

        return client.post("$baseUrl/auth/search", Fetch.XHR, body).parseAs<SearchQueryResponse>().results
            .filter { it.type != "Novel" }
    }

    private suspend fun browseManga(page: Int, query: String, filters: FilterList): MangasPage {
        val body = SearchPayload(
            page = page,
            search = query.trim(),
            years = listOfNotNull(filters.firstInstanceOrNull<YearFilter>()?.selected),
            genres = filters.firstInstanceOrNull<TagFilter>()?.checked.orEmpty(),
            types = listOfNotNull(filters.firstInstanceOrNull<TypeFilter>()?.selected),
            statuses = listOfNotNull(filters.firstInstanceOrNull<StatusFilter>()?.selected),
            sort = filters.firstInstance<SortFilter>().selected,
            genreMatchMode = filters.firstInstance<TagFilterMatch>().selected,
        ).toJsonRequestBody()

        val data = client.post("$baseUrl/wp-json/manga/v1/load", Fetch.XHR, body).parseAs<List<BrowseManga>>()

        return MangasPage(
            mangas = data.mapNotNull { it.toSMangaOrNull() },
            hasNextPage = data.size == PAGE_SIZE,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        return url.mangaSlug()?.let { fetchMangaDetails("$baseUrl/manga/$it".toHttpUrl()) }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = manga.url.parseAs<MangaUrl>()

        return SMangaUpdate(
            manga = { if (fetchDetails) fetchMangaDetails(shortLink(url.id)) else manga },
            chapters = { if (fetchChapters) fetchChapterList(url.id) else chapters },
        )
    }

    // WordPress short link, still valid when the slug has changed
    private fun shortLink(id: String) = baseUrl.toHttpUrl().newBuilder().addQueryParameter("p", id).build()

    private suspend fun fetchMangaDetails(url: HttpUrl): SManga {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val heading = document.selectFirst("h1")!!
        val info = heading.parent()!!
        val type = info.selectFirst("span:has(+ .capitalize)")!!.text()
        if (type == "Novel") throw Exception(intl["novels_unsupported"])

        val id = document.body().attrOrNull("data-manga-id")!!
        // Percent-encoded, as in the search results
        val slug = document.selectFirst("link[rel=canonical]")!!.absUrl("href").toHttpUrl().encodedPathSegments[1]
        val rating = info.select(".rating-badge span")

        return SManga(
            url = MangaUrl(id, slug).toJsonString(),
            title = heading.text(),
            altTitles = info.selectFirst("h1 + p")?.textOrNull()?.split(altTitleSeparator).orEmpty(),
            thumbnailUrl = document.selectFirst("img[alt^=Cover for]")?.absUrl("src"),
            author = document.selectFirst("div:has(+ div:containsOwn(Author & Artist))")?.textOrNull(),
            status = info.selectFirst("span.capitalize")?.text().toStatus(),
            originalLanguage = when (type) {
                "Manga" -> "ja"
                "Manhwa" -> "ko"
                "Manhua" -> "zh"
                else -> null
            },
            rating = SManga.Rating.of(rating.first()?.text()?.toDoubleOrNull(), 10, rating.last()?.text()?.parseCount()),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#description-content-tab"))
                .description(document.selectFirst("#description-content-tab + div")) // the "Background" section
                .build(),
            genres = (listOf(type) + info.select("a[href*=/tag/]").eachText()).distinct(),
            extraInfo = listOf(
                SManga.ExtraInfo(intl["year"], info.selectFirst(".capitalize + span")?.text()?.takeIf { it != UNKNOWN_YEAR }),
                SManga.ExtraInfo(intl["serialization"], document.select(".mal-serializations-section span").eachText()),
            ),
            stats = SManga.Stats(views = info.selectFirst(".view-info")?.text()?.parseCount()),
            initialized = true,
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val slugs = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
            .select("div:has(> span.capitalize:first-child:not(:contains(Novel))) + a[href*=/manga/]")
            .mapNotNull { it.absUrl("href").toHttpUrl().mangaSlug() }
        return getTitles("slug", slugs, orderBy = "include_slugs")
    }

    /** The titles whose [parameter] is in [values], which the API caps at 100. */
    protected suspend fun getTitles(parameter: String, values: List<String>, orderBy: String): List<SManga> {
        // without values the API lists every title
        if (values.isEmpty()) return emptyList()

        val url = "$baseUrl/wp-json/wp/v2/manga".toHttpUrl().newBuilder()
            .addQueryParameter(parameter, values.joinToString(","))
            .addQueryParameter("orderby", orderBy)
            .addQueryParameter("per_page", values.size.toString())
            .addQueryParameter("_embed", "wp:featuredmedia")
            .addQueryParameter("_fields", "id,slug,title,_links,_embedded")
            .build()

        return client.get(url, Fetch.XHR).parseAs<List<MangaTitle>>().map { it.toSManga() }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url.parseAs<MangaUrl>().slug}"

    // The chapter token is only accepted within about a minute of the server's clock,
    // so a skewed device clock is corrected with the server's Date header
    private var serverTimeOffset = 0L

    private fun chapterListUrl(mangaId: String, offset: Int): HttpUrl {
        val now = Instant.now().plusMillis(serverTimeOffset)
        val token = "${now.epochSecond}mng_ch_${tokenHourFormatter.format(now)}".md5().toHexString().take(16)

        return "$baseUrl/auth/manga-chapters".toHttpUrl().newBuilder()
            .addQueryParameter("manga_id", mangaId)
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", "500")
            .addQueryParameter("order", "DESC")
            .addQueryParameter("_t", token)
            .addQueryParameter("_ts", now.epochSecond.toString())
            .build()
    }

    private suspend fun fetchChapterPage(mangaId: String, offset: Int): ChapterList {
        val response = client.get(chapterListUrl(mangaId, offset), Fetch.XHR, ensureSuccess = false)
        if (response.code != 403) {
            if (!response.isSuccessful) {
                response.close()
                throw HttpException(response.code)
            }
            return response.parseAs()
        }

        val serverTime = response.headers.getDate("Date")
        response.close()
        serverTimeOffset = (serverTime ?: throw HttpException(403)).time - Instant.now().toEpochMilli()
        return client.get(chapterListUrl(mangaId, offset), Fetch.XHR).parseAs()
    }

    private suspend fun fetchChapterList(mangaId: String): List<SChapter> {
        val data = buildList {
            // the server caps each response at 500 chapters
            do {
                val page = fetchChapterPage(mangaId, size)
                addAll(page.chapters)
            } while (page.hasMore && page.chapters.isNotEmpty())
        }
        countViews(mangaId)

        val chapters = data
            .filter { it.isReadable && it.language.equals(lang, ignoreCase = true) }
            .map { it.toSChapter() }

        // A zero-width space lists the chapters without a group in the scanlator filter
        if (chapters.any { it.scanlators.isNotEmpty() }) {
            chapters.forEach { it.scanlators = it.scanlators.ifEmpty { listOf("\u200B") } }
        }

        return chapters
    }

    private fun countViews(mangaId: String) {
        val request = Request.Builder()
            .url("$baseUrl/wp-json/pviews/v1/increment/")
            .headers(headers)
            .post(mapOf("post_id" to mangaId).toJsonRequestBody())
            .fetch(Fetch.XHR)
            .build()

        client.newCall(request).enqueue(
            object : Callback {
                override fun onResponse(call: Call, response: Response) = response.close()

                override fun onFailure(call: Call, e: IOException) = Unit
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapter.url.removeSuffix("/").substringAfterLast("-")
        val url = "$baseUrl/auth/chapter-content".toHttpUrl().newBuilder()
            .addQueryParameter("chapter_id", chapterId)
            .build()

        return client.get(url, Fetch.XHR).parseAs<Pages>().images.mapIndexed { index, image ->
            Page(index, imageUrl = image)
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/browse", Fetch.DOCUMENT).asJsoup()
        fun values(button: String) = document.select("button.$button").map { it.attr("data-value") }.filter { it.isNotEmpty() }

        return FilterData(
            years = values("year-btn").map { it.toInt() },
            statuses = values("status-btn"),
            tags = document.select("button.genre-btn").map { Tag(it.selectFirst("div")!!.text(), it.attr("data-value").toInt()) },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = buildList {
            add(SearchWithFilters())
            add(Filter.Header("If unchecked, all filters will be ignored with search query"))
            add(Filter.Header("But will give more relevant results"))
            add(Filter.Separator())
            add(SortFilter())
            add(TypeFilter())
            data?.parseAs<FilterData>()?.let {
                add(StatusFilter(it.statuses))
                add(YearFilter(it.years))
                add(TagFilter(it.tags))
            }
            add(TagFilterMatch())
        }
        return FilterList(filters)
    }

    companion object {
        private const val PAGE_SIZE = 24
        private const val UNKNOWN_YEAR = "1970"
        private const val MAX_SEARCH_RESULTS = 50

        private val tokenHourFormatter = DateTimeFormatter.ofPattern("yyyyMMddHH", Locale.ROOT).withZone(ZoneOffset.UTC)
        private val altTitleSeparator = Regex(""" [/|;] """)
    }
}

internal fun HttpUrl.mangaSlug(): String? = pathSegments.takeIf { it[0] == "manga" || it[0] == "read" }?.getOrNull(1)?.ifEmpty { null }
