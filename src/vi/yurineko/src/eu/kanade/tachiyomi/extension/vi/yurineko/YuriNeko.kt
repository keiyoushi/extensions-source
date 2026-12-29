package eu.kanade.tachiyomi.extension.vi.yurineko

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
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
import keiyoushi.utils.getLocalStorage
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import kotlin.io.encoding.Base64
import kotlin.time.Instant

@Source
abstract class YuriNeko : KeiSource() {

    private val apiUrl get() = "https://api.${baseUrl.toHttpUrl().host}"
    private val cdnUrl get() = "https://cdn.${baseUrl.toHttpUrl().host}"
    private val webApiUrl get() = "$baseUrl/api/v1"

    private var cachedAuthToken: String? = null

    private val authTokenMutex = Mutex()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(authInterceptor())
        addInterceptor(loginRequiredInterceptor())
        addInterceptor(ImageDecryptor::interceptor)
        addCookie { cachedAuthToken?.let { listOf("accessToken" to it) } ?: emptyList() }
        rateLimit(3)
    }

    // The site stores its JWT in the WebView's localStorage after login
    // (mirrored to a plain `accessToken` cookie). Chapter reader pages are
    // gated server-side by that cookie; the REST API is public.

    private fun authInterceptor() = Interceptor { chain ->
        val token = cachedAuthToken
        val host = chain.request().url.host
        val baseHost = baseUrl.toHttpUrl().host
        val isApiHost = host == baseHost || host == "api.$baseHost"
        val request = if (token == null || !isApiHost) {
            chain.request()
        } else {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        }
        chain.proceed(request)
    }

    private fun loginRequiredInterceptor() = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        val responseUrl = response.request.url
        val isLoginPage = responseUrl.host == baseUrl.toHttpUrl().host &&
            responseUrl.encodedPath == "/login"

        if (isLoginPage) {
            cachedAuthToken = null
            response.close()
            throw IOException(loginRequiredMessage)
        }
        response
    }

    private suspend fun loadAuthToken() = authTokenMutex.withLock {
        // Re-read whenever the cache is empty so users can log in via WebView
        // and retry without restarting the app.
        if (cachedAuthToken != null) return@withLock
        cachedAuthToken = try {
            getLocalStorage(baseUrl, "accessToken")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$apiUrl/mangas".toHttpUrl().newBuilder()
            .addQueryParameter("limit", popularLimit.toString())
            .addQueryParameter("sort", "views")
            .build()
        val payload = client.get(url, Fetch.XHR).parseAs<MangaListDto>()
        return MangasPage(
            mangas = payload.data.excludingNovels().map(::mangaFromDto),
            hasNextPage = false,
        )
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$apiUrl/mangas".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", latestLimit.toString())
            .addQueryParameter("sort", "latest")
            .build()
        val payload = client.get(url, Fetch.XHR).parseAs<MangaListDto>()
        return MangasPage(
            mangas = payload.data.excludingNovels().map(::mangaFromDto),
            hasNextPage = payload.page < payload.lastPage,
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val tag = filters.firstInstanceOrNull<TagFilter>()?.selected
        val groupId = filters.firstInstanceOrNull<GroupFilter>()?.selected
        val doujinId = filters.firstInstanceOrNull<DoujinFilter>()?.selected
        val authorSlug = filters.firstInstanceOrNull<AuthorFilter>()?.selected
        val artistSlug = filters.firstInstanceOrNull<ArtistFilter>()?.selected
        val coupleSlug = filters.firstInstanceOrNull<CoupleFilter>()?.selected
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: "latest"

        val url = "$apiUrl/mangas".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", searchLimit.toString())
            addQueryParameter("sort", sort)
            query.takeIf(String::isNotBlank)?.let { addQueryParameter("search", it) }
            tag?.let { addQueryParameter("tags", it) }
            groupId?.let { addQueryParameter("groupId", it) }
            authorSlug?.let { addQueryParameter("authorSlugs", it) }
            artistSlug?.let { addQueryParameter("artistSlugs", it) }
            coupleSlug?.let { addQueryParameter("coupleSlugs", it) }
            doujinId?.let {
                addQueryParameter("isDoujin", "true")
                addQueryParameter("originalStoryId", it)
            }
        }.build()
        val payload = client.get(url, Fetch.XHR).parseAs<MangaListDto>()
        return MangasPage(
            mangas = payload.data.excludingNovels().map(::mangaFromDto),
            hasNextPage = payload.page < payload.lastPage,
        )
    }

    private suspend fun fetchMangaDetails(
        mangaId: String,
        mangaUrl: String,
        existingMemo: JsonObject = JsonObject(emptyMap()),
    ): SManga {
        val details = client.get("$apiUrl/mangas/$mangaId", Fetch.XHR).parseAs<MangaDetailsDto>()

        val authors = details.linkedAuthors.map(LinkedPersonDto::name).joinToString()
        val artists = details.linkedArtists.map(LinkedPersonDto::name).joinToString()
        val genres = details.tags.map(TagDto::name)
        val title = details.title

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = details.alternativeTitles
                .orEmpty()
                .flatMap { it.split(';') }
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != title }
                .distinct(),
            thumbnailUrl = cdnImageUrl(details.thumbnailUrl),
            banner = cdnImageUrl(details.bgImage),
            author = authors.takeIf(String::isNotEmpty),
            artist = artists.takeIf(String::isNotEmpty),
            status = parseStatus(details.status),
            originalLanguage = comicTypeLanguage(details.type),
            contentRating = if (details.isR18 == true) SManga.ContentRating.Adults else null,
            description = details.description?.let { html ->
                MarkdownDescription.Builder()
                    .description(Jsoup.parseBodyFragment(html, baseUrl).body())
                    .build()
            },
            genres = genres,
            rating = SManga.Rating.of(details.averageRating, 10, details.ratingCount),
            stats = SManga.Stats(
                views = details.views,
                followers = details.favoritesCount,
            ),
            extraInfo = listOfNotNull(
                details.group?.name?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
            memo = existingMemo.withMangaId(mangaId),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga") return null

        val mangaId = url.mangaIdOrNull() ?: extractMangaIdFromDocument(client.get(url, Fetch.DOCUMENT).asJsoup()) ?: return null
        return fetchMangaDetails(mangaId, "/manga/$mangaId").apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val cachedMangaId = manga.memo["mangaId"]?.stringOrNull
        val mangaId = cachedMangaId
            ?: getMangaUrl(manga).toHttpUrl().mangaIdOrNull()
            ?: extractMangaIdFromDocument(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())
            ?: throw IllegalArgumentException("Không tìm thấy manga id từ URL: ${manga.url}")
        return SMangaUpdate(
            manga = {
                when {
                    fetchDetails -> fetchMangaDetails(mangaId, "/manga/$mangaId", manga.memo)
                    cachedMangaId == null -> manga.apply { memo = memo.withMangaId(mangaId) }
                    else -> manga
                }
            },
            chapters = {
                if (fetchChapters) fetchAllChapters(mangaId) else chapters
            },
        )
    }

    private fun List<MangaDto>.excludingNovels() = filter { it.type != "NOVEL" }

    private fun mangaFromDto(manga: MangaDto): SManga = SManga(
        url = "/manga/${manga.id}",
        title = manga.title,
        thumbnailUrl = cdnImageUrl(manga.thumbnailUrl),
        memo = JsonObject(emptyMap()).withMangaId(manga.id),
    )

    private fun parseStatus(status: String?): SManga.Status = when (status) {
        "ONGOING" -> SManga.Status.ONGOING
        "COMPLETED" -> SManga.Status.COMPLETED
        "ON_HIATUS", "HIATUS" -> SManga.Status.ON_HIATUS
        "CANCELLED", "CANCELED" -> SManga.Status.CANCELLED
        "DROPPED" -> SManga.Status.DROPPED
        else -> SManga.Status.UNKNOWN
    }

    private suspend fun fetchAllChapters(mangaId: String): List<SChapter> = fetchChaptersFromChapterApi(mangaId).map { chapter ->
        SChapter(
            url = "/manga/$mangaId/${chapter.id}",
            name = chapterName(chapter),
            number = chapter.chapterNumber?.toDoubleOrNull() ?: chapter.order ?: Double.NaN,
            scanlators = chapter.scanlators(),
            dateUpload = Instant.tryParse(chapter.publishedAt ?: chapter.createdAt),
            stats = SChapter.Stats(views = chapter.views),
        )
    }

    private fun ChapterDto.scanlators(): List<String> {
        val names = buildList {
            addAll(collabGroups.orEmpty().map { it.name })
            group?.name?.let { add(it) }
        }
        return names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private suspend fun fetchChaptersFromChapterApi(mangaId: String): List<ChapterDto> = coroutineScope {
        val chapters = linkedMapOf<String, ChapterDto>()
        val firstPage = fetchChapterPage(mangaId, 1)
        val pages = listOf(firstPage) + (2..firstPage.pageCount.coerceAtLeast(1)).map { page ->
            async { fetchChapterPage(mangaId, page) }
        }.awaitAll()

        pages.forEach { payload ->
            payload.data.forEach { chapter ->
                chapters.getOrPut(chapter.id) { chapter }
            }
        }

        chapters.values.sortedByDescending(::chapterSortValue)
    }

    private suspend fun fetchChapterPage(mangaId: String, page: Int): ChapterListDto {
        val url = "$webApiUrl/chapters/$mangaId".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", chapterListLimit.toString())
            .addQueryParameter("sort", "desc")
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    private fun chapterSortValue(chapter: ChapterDto): Double = chapter.order ?: chapter.chapterNumber?.toDoubleOrNull() ?: Double.NEGATIVE_INFINITY

    private fun chapterName(chapter: ChapterDto): String {
        val chapterTitle = (chapter.title ?: chapter.name)?.takeIf(String::isNotBlank)
        if (chapterTitle != null && chapterNumberedTitleRegex.containsMatchIn(chapterTitle)) return chapterTitle

        val chapterNumber = chapter.chapterNumber ?: return chapterTitle ?: "Chương ?"

        val baseName = if (
            chapterNumber.startsWith("Chương", ignoreCase = true) ||
            chapterNumber.startsWith("Chapter", ignoreCase = true)
        ) {
            chapterNumber
        } else {
            "Chương $chapterNumber"
        }

        return chapterTitle?.let { "$baseName: $it" } ?: baseName
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        loadAuthToken()
        if (cachedAuthToken == null) throw IOException(loginRequiredMessage)

        val document = loadChapterDocument(getChapterUrl(chapter))
        val imageUrls = parsePageUrls(document)
        if (imageUrls.isEmpty()) throw IOException(loginRequiredMessage)

        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    // The stored chapter url is "/manga/<mangaId>/<chapterId>"; the site now answers it with a Next.js soft redirect
    // (meta refresh) to the slug page "/manga/<mangaSlug>/<chapterSlug>", which holds the reader images
    private suspend fun loadChapterDocument(url: String): Document {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val redirectPath = document.selectFirst("meta#__next-page-redirect")
            ?.attr("content")
            ?.substringAfter("url=", "")
            ?.takeIf { it.isNotBlank() }
            ?: return document
        return client.get("$baseUrl$redirectPath", Fetch.DOCUMENT).asJsoup()
    }

    private fun parsePageUrls(document: Document): List<String> = parsePageUrlsFromChapterData(document)
        .ifEmpty { parsePageUrlsFromNextImage(document) }

    private fun parsePageUrlsFromChapterData(document: Document): List<String> {
        val scriptText = document.select("script").joinToString("\n") { it.data() }

        return chapterPageUrlRegex.findAll(scriptText)
            .map { it.value }
            .mapNotNull(::normalizeChapterImageUrl)
            .distinct()
            .toList()
    }

    private fun parsePageUrlsFromNextImage(document: Document): List<String> = document.select("img[src], img[srcset]")
        .mapNotNull(::parsePageUrlFromImageElement)
        .distinct()
        .toList()

    private fun parsePageUrlFromImageElement(element: Element): String? {
        val directUrl = normalizeChapterImageUrl(element.absUrl("src"))
        if (directUrl != null) return directUrl

        val srcUrl = parseNextImageUrl(element.absUrl("src"))
        if (srcUrl != null) return srcUrl

        return element.attr("srcset")
            .split(',')
            .map(String::trim)
            .map { it.substringBefore(' ') }
            .firstNotNullOfOrNull(::parseNextImageUrl)
    }

    private fun parseNextImageUrl(rawUrl: String?): String? {
        val value = rawUrl?.takeIf(String::isNotBlank) ?: return null
        val httpUrl = value.toHttpUrlOrNull()
            ?: "$baseUrl$value".toHttpUrlOrNull()
            ?: return null
        return normalizeChapterImageUrl(httpUrl.queryParameter("url"))
            ?: normalizeChapterImageUrl(value)
    }

    override fun getImageRequest(page: Page): Request {
        val imageUrl = page.imageUrl!!
        val xIk = ImageDecryptor.extractKey(imageUrl)

        val imageHeaders = headersBuilder().apply {
            xIk?.let { set("x-ik", it) }
        }.build()

        return super.getImageRequest(page).newBuilder()
            .headers(imageHeaders)
            .cacheControl(DEFAULT_CACHE_CONTROL)
            .build()
    }

    private fun cdnImageUrl(path: String?): String? {
        val value = path?.takeIf(String::isNotBlank) ?: return null
        return if (value.startsWith("http://") || value.startsWith("https://")) {
            value
        } else {
            "$cdnUrl/${value.removePrefix("/")}"
        }
    }

    private fun normalizeChapterImageUrl(value: String?): String? {
        val raw = value?.takeIf(String::isNotBlank) ?: return null
        val unescaped = raw
            .trimEnd('\\')
            .replace("\\u0026", "&")
            .replace("\\/", "/")
        val resolved = decodeApiImageUrl(unescaped) ?: unescaped

        return when {
            resolved.startsWith("http://") || resolved.startsWith("https://") -> {
                resolved.takeIf { chapterImagePathRegex.containsMatchIn(it) }
            }
            resolved.startsWith("/chapters/") || resolved.startsWith("chapters/") -> {
                cdnImageUrl(resolved)
            }
            resolved.startsWith("/api/img") -> {
                "$baseUrl$resolved"
            }
            else -> null
        }
    }

    private fun decodeApiImageUrl(rawValue: String): String? {
        val value = rawValue.takeIf { it.contains("/api/img") } ?: return null
        val url = value.toHttpUrlOrNull()
            ?: "$baseUrl${value.takeIf { it.startsWith("/") } ?: "/$value"}".toHttpUrlOrNull()
            ?: return null
        val encoded = url.queryParameter("d")?.takeIf(String::isNotBlank) ?: return null
        val decoded = try {
            base64.decode(encoded.replace('-', '+').replace('_', '/')).decodeToString()
        } catch (_: IllegalArgumentException) {
            return null
        }

        return decoded.substringBefore('|')
            .takeIf { it.startsWith("http") || it.startsWith("/chapters/") || it.startsWith("chapters/") }
    }

    private fun extractMangaIdFromDocument(document: Document): String? = document.select("a[href*=/manga/]")
        .asSequence()
        .mapNotNull { it.absUrl("href").toHttpUrlOrNull()?.mangaIdOrNull() }
        .firstOrNull()

    private fun HttpUrl.mangaIdOrNull(): String? {
        val mangaIndex = pathSegments.indexOf("manga")
        val mangaId = if (mangaIndex != -1) pathSegments.getOrNull(mangaIndex + 1) else null

        return mangaId
            ?.takeIf(uuidRegex::matches)
            ?: pathSegments.firstOrNull(uuidRegex::matches)
    }

    private fun JsonObject.withMangaId(mangaId: String): JsonObject = JsonObject(this + ("mangaId" to mangaId.toJsonElement()))

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val mangaId = manga.memo["mangaId"]?.stringOrNull
            ?: "$baseUrl${manga.url}".toHttpUrl().mangaIdOrNull()
            ?: throw IllegalArgumentException("Không tìm thấy manga id từ URL: ${manga.url}")
        val related = client.get("$apiUrl/mangas/$mangaId/related", Fetch.XHR).parseAs<List<MangaDto>>()
        return related.excludingNovels().map(::mangaFromDto)
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val doujins = async { fetchDoujinOptions() }
        val authors = async { fetchCategoryOptions("authors") }
        val artists = async { fetchCategoryOptions("artists") }
        val tags = async { fetchCategoryOptions("tags") }
        val groups = async { fetchGroupOptions() }
        val couples = async { fetchCategoryOptions("couples") }

        FilterData(
            doujins = doujins.await(),
            authors = authors.await(),
            artists = artists.await(),
            tags = tags.await(),
            groups = groups.await(),
            couples = couples.await(),
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<FilterData>())

    private suspend fun fetchCategoryOptions(endpoint: String): List<FilterOption> = coroutineScope {
        val items = linkedMapOf<String, FilterOption>()
        val firstPage = fetchCategoryPage(endpoint, 1)
        val pages = listOf(firstPage) + (2..firstPage.pageCount.coerceAtLeast(1)).map { page ->
            async { fetchCategoryPage(endpoint, page) }
        }.awaitAll()

        pages.forEach { payload ->
            payload.data.forEach { item ->
                items.getOrPut(item.id) { FilterOption(item.name, item.slug) }
            }
        }

        items.values.sortedBy { it.name.lowercase() }
    }

    private suspend fun fetchCategoryPage(endpoint: String, page: Int): SlugCategoryListDto {
        val url = "$apiUrl/$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", filterLimit.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    private suspend fun fetchDoujinOptions(): List<FilterOption> = coroutineScope {
        val doujins = linkedMapOf<String, FilterOption>()
        val firstPage = fetchDoujinPage(1)
        val pages = listOf(firstPage) + (2..firstPage.pageCount.coerceAtLeast(1)).map { page ->
            async { fetchDoujinPage(page) }
        }.awaitAll()

        pages.forEach { payload ->
            payload.data.forEach { doujin ->
                doujins.getOrPut(doujin.id) { FilterOption(doujin.displayName, doujin.id) }
            }
        }

        doujins.values.sortedBy { it.name.lowercase() }
    }

    private suspend fun fetchDoujinPage(page: Int): DoujinListDto {
        val url = "$apiUrl/doujins".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", filterLimit.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    private suspend fun fetchGroupOptions(): List<FilterOption> = coroutineScope {
        val groups = linkedMapOf<String, FilterOption>()
        val firstPage = fetchGroupPage(1)
        val pages = listOf(firstPage) + (2..firstPage.meta.totalPages.coerceAtLeast(1)).map { page ->
            async { fetchGroupPage(page) }
        }.awaitAll()

        pages.forEach { payload ->
            payload.items.forEach { group ->
                groups.getOrPut(group.id) { FilterOption(group.name, group.id) }
            }
        }

        groups.values.sortedBy { it.name.lowercase() }
    }

    private suspend fun fetchGroupPage(page: Int): GroupListDto {
        val url = "$apiUrl/groups".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", filterLimit.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    private val base64 = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

    private val loginRequiredMessage = "Truyện này cần đăng nhập bằng webview bằng tài khoản phù hợp để xem"

    private val popularLimit = 10
    private val latestLimit = 16
    private val searchLimit = 20
    private val chapterListLimit = 50
    private val filterLimit = 100

    private val uuidRegex = Regex(
        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
        RegexOption.IGNORE_CASE,
    )
    private val chapterNumberedTitleRegex = Regex("""^(chap|chương|chapter)\s*\d""", RegexOption.IGNORE_CASE)
    private val chapterPageUrlRegex = Regex("""(?:/api/img\?[^"'\s]+|/?chapters/[^"'\\\s]+)""")
    private val chapterImagePathRegex = Regex("""(?:^|/)chapters/""")
}
