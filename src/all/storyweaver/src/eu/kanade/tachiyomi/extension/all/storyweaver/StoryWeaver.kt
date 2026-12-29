package eu.kanade.tachiyomi.extension.all.storyweaver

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import java.time.format.DateTimeFormatter

@Source
abstract class StoryWeaver : KeiSource() {

    override val supportsFilterFetching = true

    private val sessionLock = Any()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(::pageRenderIntercept)
        .addInterceptor(::sessionIntercept)

    private fun sessionIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.encodedPath.startsWith("/node/api/")) {
            return chain.proceed(request)
        }

        val hasSession = client.cookieJar.loadForRequest(SESSION_URL).any { it.name == SESSION_COOKIE }
        if (!hasSession) {
            refreshSession(chain)
        }

        val response = chain.proceed(request)
        if (response.code == 401 || response.code == 403 || isExpiredTokenResponse(response)) {
            response.close()
            refreshSession(chain)
            return chain.proceed(request)
        }
        return response
    }

    private fun isExpiredTokenResponse(response: Response): Boolean {
        val contentType = response.header("Content-Type") ?: return false
        if (!contentType.contains("json", ignoreCase = true)) return false
        val preview = response.peekBody(256).string()
        return preview.contains("Expired or invalid token", ignoreCase = true)
    }

    private fun refreshSession(chain: Interceptor.Chain) {
        synchronized(sessionLock) {
            val req = Request.Builder()
                .url(SESSION_URL)
                .headers(headers)
                .build()
            chain.proceed(req).close()
        }
    }

    private fun pageRenderIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != SYNTHETIC_HOST) {
            return chain.proceed(request)
        }

        val imageUrl = request.url.queryParameter("img")?.takeIf(String::isNotBlank)
        val text = request.url.queryParameter("text").orEmpty()
        val isCover = request.url.queryParameter("cover") == "true"
        val isRtl = request.url.queryParameter("rtl") == "true"

        val imageBytes = imageUrl?.let { url ->
            val imgReq = Request.Builder()
                .url(url)
                .headers(headers)
                .build()
            chain.proceed(imgReq).use { resp ->
                if (resp.isSuccessful) resp.body.bytes() else null
            }
        }

        val jpeg = StoryPageRenderer.render(
            imageBytes = imageBytes,
            text = text,
            isCover = isCover,
            isRtl = isRtl,
        )

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "image/jpeg")
            .body(jpeg.toResponseBody("image/jpeg".toMediaType()))
            .build()
    }

    override fun getHomeUrl(): String = "$baseUrl/en/stories"

    override suspend fun getPopularMangaList(page: Int): MangasPage = searchStories(page = page, sort = "Most Viewed")

    override suspend fun getLatestMangaList(page: Int): MangasPage = searchStories(page = page, sort = "New Arrivals")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selectedValue ?: "Most Viewed"
        val levels = filters.firstInstanceOrNull<LevelFilter>()?.state
            ?.filter { it.state }?.map { it.value }.orEmpty()
        val storyTypes = filters.firstInstanceOrNull<StoryTypeFilter>()?.state
            ?.filter { it.state }?.map { it.value }.orEmpty()
        val categories = filters.firstInstanceOrNull<CategoryFilter>()?.state
            ?.filter { it.state }?.map { it.value }.orEmpty()
        val publishers = filters.firstInstanceOrNull<PublisherFilter>()?.state
            ?.filter { it.state }?.map { it.value }.orEmpty()
        val languages = filters.firstInstanceOrNull<LanguageFilter>()?.state
            ?.filter { it.state }?.map { it.value }.orEmpty()

        return searchStories(
            page = page,
            query = query.trim().takeIf(String::isNotEmpty),
            sort = sort,
            levels = levels,
            storyTypes = storyTypes,
            categories = categories,
            publishers = publishers,
            languages = languages,
        )
    }

    private suspend fun searchStories(
        page: Int,
        query: String? = null,
        sort: String = "Most Viewed",
        levels: List<String> = emptyList(),
        storyTypes: List<String> = emptyList(),
        categories: List<String> = emptyList(),
        publishers: List<String> = emptyList(),
        languages: List<String> = emptyList(),
    ): MangasPage {
        val url = "$NODE_API/books-search".toHttpUrl().newBuilder().apply {
            addQueryParameter("per_page", PAGE_SIZE.toString())
            addQueryParameter("page", page.toString())
            addQueryParameter("sort", sort)
            if (query != null) addQueryParameter("query", query)
            levels.forEach { addQueryParameter("levels[]", it) }
            storyTypes.forEach { addQueryParameter("story_type[]", it) }
            categories.forEach { addQueryParameter("categories[]", it) }
            publishers.forEach { addQueryParameter("publishers[]", it) }
            languages.forEach { addQueryParameter("languages[]", it) }
        }.build()

        val response = client.get(url, headers, Fetch.XHR).parseAs<SearchResponseDto>()
        val mangas = response.data.mapNotNull { dto ->
            if (dto.slug.isBlank() || dto.title.isBlank()) return@mapNotNull null
            SManga(
                url = dto.slug,
                title = dto.title,
                thumbnailUrl = dto.coverImage?.bestUrl(),
            )
        }
        val totalPages = response.metadata?.totalPages ?: 1
        return MangasPage(mangas, hasNextPage = page < totalPages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val storiesIdx = segments.indexOf("stories")
        if (storiesIdx == -1) return null
        val slug = segments.getOrNull(storiesIdx + 1)?.takeIf { it.isNotBlank() && it != "embed" }
            ?: return null
        val detail = client.get("$NODE_API/stories/$slug", headers, Fetch.XHR)
            .parseAs<StoryDetailResponseDto>().data ?: return null
        return SManga(
            url = detail.slug.ifBlank { slug },
            title = detail.name,
            thumbnailUrl = detail.coverImage?.bestUrl(),
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url
        val detail = if (fetchDetails || fetchChapters) {
            client.get("$NODE_API/stories/$slug", headers, Fetch.XHR)
                .parseAs<StoryDetailResponseDto>().data
        } else {
            null
        }

        return SMangaUpdate(
            manga = {
                if (!fetchDetails || detail == null) {
                    manga
                } else {
                    val extra = client.get("$NODE_API/stories/$slug/translations_and_videos", headers, Fetch.XHR)
                        .parseAs<TranslationsAndVideosResponseDto>().data

                    val metadataLines = buildList {
                        detail.language?.takeIf(String::isNotBlank)?.let { add("Language: $it") }
                        detail.level?.takeIf(String::isNotBlank)?.let { add("Level: ${levelLabel(it)}") }
                        detail.publisher?.name?.takeIf(String::isNotBlank)?.let { add("Publisher: $it") }
                        if (detail.readsCount > 0) add("Reads: ${detail.readsCount}")
                        if (detail.likesCount > 0) add("Likes: ${detail.likesCount}")
                        detail.awardsDetails?.takeIf { it.isNotEmpty() }?.let { awards ->
                            add("Awards: ${awards.joinToString { it.description }}")
                        }
                        detail.copyrightNotice?.takeIf(String::isNotBlank)?.let { add(it) }
                    }

                    val description = buildList {
                        detail.description?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
                        if (metadataLines.isNotEmpty()) add(metadataLines.joinToString("\n"))
                    }.joinToString("\n\n").ifBlank { null }

                    val genres = buildList {
                        extra?.categories?.mapNotNull { it.name.takeIf(String::isNotBlank) }?.let(::addAll)
                        detail.level?.takeIf(String::isNotBlank)?.let { add(levelLabel(it)) }
                        if (detail.isAudio) add("Readalong")
                        if (detail.isGif) add("GIF")
                    }.distinct()

                    SManga(
                        url = slug,
                        title = detail.name.ifBlank { manga.title },
                        author = detail.authors.joinToString { it.name }.ifBlank { null },
                        artist = detail.illustrators.joinToString { it.name }.ifBlank { null },
                        description = description,
                        genres = genres,
                        status = SManga.Status.COMPLETED,
                        thumbnailUrl = detail.coverImage?.bestUrl() ?: manga.thumbnailUrl,
                    )
                }
            },
            chapters = {
                if (!fetchChapters || detail == null) {
                    chapters
                } else {
                    listOf(
                        SChapter(
                            url = slug,
                            name = "Read Story",
                            number = 1.0,
                            scanlators = listOfNotNull(detail.publisher?.name?.takeIf(String::isNotBlank)),
                            dateUpload = parseDate(detail.publishedDate),
                            language = detail.language?.takeIf(String::isNotBlank),
                            thumbnail = detail.coverImage?.bestUrl()?.let { SChapter.Thumbnail(it) },
                        ),
                    )
                }
            },
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/en/stories/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/en/stories/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val slug = chapter.url
        val readHeaders = headers.newBuilder()
            .set("Origin", baseUrl)
            .build()

        val readData = client.get("$baseUrl/api/v1/stories/$slug/read?ignore_count=false", readHeaders, Fetch.XHR.from("$baseUrl/en/stories/$slug"))
            .parseAs<ReadResponseDto>().data ?: return emptyList()

        val isRtl = readData.isLanguageRtl
        val orderedPages = readData.pages.sortedBy { it.pagePosition }

        return orderedPages.mapIndexedNotNull { index, pageDto ->
            val type = pageDto.pageType.orEmpty()
            if (type == "BackInnerCoverPage") return@mapIndexedNotNull null

            val imageUrl = pageDto.coverImage?.bestUrl()
            val text = extractPageText(pageDto.html, type)

            val pageUrl = when {
                imageUrl == null && text.isBlank() -> return@mapIndexedNotNull null
                text.isBlank() && imageUrl != null -> imageUrl
                else -> buildSyntheticPageUrl(
                    imageUrl = imageUrl,
                    text = text,
                    isCover = type == "FrontCoverPage",
                    isRtl = isRtl,
                )
            }
            Page(index = index, imageUrl = pageUrl)
        }
    }

    private fun extractPageText(html: String?, pageType: String): String {
        if (html.isNullOrBlank()) return ""
        val doc = Jsoup.parseBodyFragment(html)

        return when (pageType) {
            "FrontCoverPage" -> {
                val title = doc.selectFirst(".cover_title, .title, h1, h2")?.text().orEmpty()
                val authors = doc.select(".cover_author, .author, .illustrator").map { it.text() }.filter(String::isNotEmpty)
                buildList {
                    if (title.isNotEmpty()) add(title)
                    if (authors.isNotEmpty()) add(authors.joinToString("\n"))
                }.joinToString("\n\n")
            }
            "BackCoverPage" -> {
                val title = doc.selectFirst(".back_cover_title")?.text().orEmpty()
                val synopsis = doc.selectFirst(".synopsis")?.text().orEmpty()
                val levelHelp = doc.selectFirst(".reading_level_help")?.text().orEmpty()
                buildList {
                    if (title.isNotEmpty()) add(title)
                    if (synopsis.isNotEmpty()) add(synopsis)
                    if (levelHelp.isNotEmpty()) add(levelHelp)
                }.joinToString("\n\n")
            }
            else -> {
                val paragraphs = doc.select("div.content p, p")
                    .map { it.text() }
                    .filter(String::isNotEmpty)
                if (paragraphs.isNotEmpty()) {
                    paragraphs.joinToString("\n\n")
                } else {
                    doc.selectFirst("div.content")?.text().orEmpty()
                }
            }
        }
    }

    private fun buildSyntheticPageUrl(
        imageUrl: String?,
        text: String,
        isCover: Boolean,
        isRtl: Boolean,
    ): String = "https://$SYNTHETIC_HOST/page".toHttpUrl().newBuilder().apply {
        if (imageUrl != null) addQueryParameter("img", imageUrl)
        addQueryParameter("text", text)
        if (isCover) addQueryParameter("cover", "true")
        if (isRtl) addQueryParameter("rtl", "true")
    }.build().toString()

    override suspend fun fetchFilterData(): JsonElement {
        val data = client.get("$NODE_API/books/filters", headers, Fetch.XHR)
            .parseAs<FiltersResponseDto>().data ?: return JsonNull
        return data.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FiltersDataDto>()

        val filters = buildList<Filter<*>> {
            add(SortFilter())
            add(LevelFilter())
            add(StoryTypeFilter())
            filterData?.category?.queryValues?.takeIf { it.isNotEmpty() }?.let { add(CategoryFilter(it)) }
            filterData?.publisher?.queryValues?.takeIf { it.isNotEmpty() }?.let { add(PublisherFilter(it)) }
            filterData?.language?.queryValues?.takeIf { it.isNotEmpty() }?.let { add(LanguageFilter(it)) }
        }
        return FilterList(filters)
    }

    private fun levelLabel(level: String): String = when (level) {
        "5" -> "Level 1 (Emergent Readers)"
        else -> "Level $level"
    }

    private fun parseDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return DATE_FORMAT.tryParseDate(raw)
    }

    companion object {
        private const val NODE_API = "https://storyweaver.org.in/node/api/v1"
        private const val SESSION_COOKIE = "_session_id"
        private const val SYNTHETIC_HOST = "storyweaver.invalid"
        private const val PAGE_SIZE = 24
        private val SESSION_URL = "https://storyweaver.org.in/en/stories".toHttpUrl()
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy")
    }
}
