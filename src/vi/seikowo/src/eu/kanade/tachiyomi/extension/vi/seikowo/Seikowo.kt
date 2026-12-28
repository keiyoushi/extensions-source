package eu.kanade.tachiyomi.extension.vi.seikowo

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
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
import keiyoushi.utils.get
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.parser.Parser
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Instant

@Source
abstract class Seikowo : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page > 1) return MangasPage(emptyList(), false)

        val url = "$baseUrl/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()

        val scriptData = client.get(url, Fetch.DOCUMENT).asJsoup()
            .selectFirst("script:containsData(window.__POPULAR_POST__)")
            ?.data()
            .orEmpty()

        val mangas = popularDataRegex.find(scriptData)
            ?.groupValues
            ?.getOrNull(1)
            .orEmpty()
            .let { popularItemRegex.findAll(it) }
            .mapNotNull { match ->
                val title = decodeHtmlEntities(match.groupValues[1])
                val url = match.groupValues[2]
                val thumbnail = match.groupValues[3].ifBlank { null }
                val relativeUrl = toRelativeUrl(url) ?: return@mapNotNull null

                SManga(
                    url = relativeUrl,
                    title = title,
                    thumbnailUrl = thumbnail,
                )
            }
            .take(10)
            .toList()

        return MangasPage(mangas, false)
    }

    private fun toRelativeUrl(url: String): String? {
        val httpUrl = url.toHttpUrlOrNull() ?: return null
        if (httpUrl.host != baseUrl.toHttpUrl().host) return null

        val query = httpUrl.encodedQuery
        return if (query.isNullOrEmpty()) {
            httpUrl.encodedPath
        } else {
            "${httpUrl.encodedPath}?$query"
        }
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val startIndex = ((page - 1) * 30) + 1
        val url = feedUrlBuilder()
            .addQueryParameter("max-results", "30")
            .addQueryParameter("start-index", startIndex.toString())
            .build()

        val feed = client.get(url, Fetch.XHR).parseAs<FeedResponseDto>().feed
        val rawEntries = feed.entry.orEmpty()
        val mangas = rawEntries.mapNotNull(::toCatalogueEntry).map { it.toSManga() }

        val total = feed.totalResults?.value?.toIntOrNull()
        val hasNextPage = if (total != null) {
            startIndex - 1 + rawEntries.size < total
        } else {
            rawEntries.size >= 30
        }

        return MangasPage(mangas, hasNextPage)
    }

    private fun feedUrlBuilder() = "$baseUrl/feeds/posts/default".toHttpUrl().newBuilder()
        .addQueryParameter("alt", "json")
        .addQueryParameter("orderby", "updated")

    private fun toCatalogueEntry(entry: FeedEntryDto): CatalogueEntry? {
        val metadata = parseMetadata(entry.content?.value) ?: return null
        val postId = entry.id?.value
            ?.substringAfterLast("post-", missingDelimiterValue = "")
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val title = metadata.title

        val absoluteUrl = entry.link
            .orEmpty()
            .firstOrNull { it.rel == "alternate" }
            ?.href
            ?: return null

        val relativeUrl = toRelativeUrl(absoluteUrl) ?: return null

        return CatalogueEntry(
            postId = postId,
            title = decodeHtmlEntities(title),
            url = relativeUrl,
            thumbnailUrl = metadata.coverImage ?: entry.thumbnail?.url,
            updatedAt = Instant.tryParse(entry.updated?.value),
            publishedAt = Instant.tryParse(entry.published?.value),
            commentsCount = entry.commentsCount?.value?.toIntOrNull() ?: 0,
            statusTerm = statusTerm(entry, metadata),
            genres = genreTerms(entry, metadata),
        )
    }

    private fun statusTerm(entry: FeedEntryDto, metadata: SeriesMetadataDto): String? {
        val normalizedStatus = metadata.status?.lowercase(Locale.ROOT)
        if (normalizedStatus != null) {
            if (normalizedStatus.contains("complete")) return "Status_Completed"
            if (normalizedStatus.contains("ongoing")) return "Status_Ongoing"
        }

        return entry.category
            .orEmpty()
            .mapNotNull { it.term }
            .firstOrNull { it.startsWith("Status_") }
    }

    private fun genreTerms(entry: FeedEntryDto, metadata: SeriesMetadataDto): Set<String> {
        val fromLabels = entry.category
            .orEmpty()
            .mapNotNull { it.term }

        return (fromLabels + metadata.tags.orEmpty())
            .map { decodeHtmlEntities(it).trim() }
            .filterNot(::isInternalLabel)
            .toSet()
    }

    private fun isInternalLabel(label: String): Boolean = label.isBlank() ||
        label.startsWith("ID_", ignoreCase = true) ||
        label.startsWith("Type_", ignoreCase = true) ||
        label.startsWith("Status_", ignoreCase = true) ||
        label.startsWith("Parent_", ignoreCase = true) ||
        label.equals("Data_Node", ignoreCase = true)

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selectedValue
        val sort = filters.firstInstanceOrNull<SortByFilter>()?.selectedValue ?: "updated"
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selectedValue

        val filtered = fetchCatalogueEntries()
            .asSequence()
            .filter { entry ->
                query.isEmpty() || entry.title.contains(query, ignoreCase = true)
            }
            .filter { entry ->
                status == null || entry.statusTerm?.equals(status, ignoreCase = true) == true
            }
            .filter { entry ->
                genre == null || entry.genres.any { it.equals(genre, ignoreCase = true) }
            }
            .let { entries ->
                when (sort) {
                    "published" -> entries.sortedByDescending { it.publishedAt }
                    "title" -> entries.sortedBy { it.title.lowercase(Locale.ROOT) }
                    "popular" -> entries.sortedWith(
                        compareByDescending<CatalogueEntry> { it.commentsCount }
                            .thenByDescending { it.updatedAt },
                    )

                    else -> entries.sortedByDescending { it.updatedAt }
                }
            }
            .map { it.toSManga() }
            .toList()

        return MangasPage(filtered, false)
    }

    private suspend fun fetchCatalogueEntries(): List<CatalogueEntry> = coroutineScope {
        val feedBatchSize = 150
        val firstFeed = fetchCatalogueFeed(1, feedBatchSize)
        val totalResults = firstFeed.totalResults?.value?.toIntOrNull() ?: firstFeed.entry.orEmpty().size
        val remainingFeeds = generateSequence(feedBatchSize + 1) { it + feedBatchSize }
            .takeWhile { it <= totalResults }
            .map { startIndex ->
                async { fetchCatalogueFeed(startIndex, feedBatchSize) }
            }
            .toList()
            .awaitAll()

        (listOf(firstFeed) + remainingFeeds)
            .flatMap { it.entry.orEmpty() }
            .mapNotNull(::toCatalogueEntry)
    }

    private suspend fun fetchCatalogueFeed(startIndex: Int, maxResults: Int) = feedUrlBuilder()
        .addQueryParameter("max-results", maxResults.toString())
        .addQueryParameter("start-index", startIndex.toString())
        .build()
        .let { client.get(it, Fetch.XHR).parseAs<FeedResponseDto>().feed }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || !url.encodedPath.endsWith(".html")) return null

        val sourcePath = url.encodedPath
        val postId = fetchPostId(sourcePath)
        val entry = fetchFeedEntry(postId)
        val metadata = parseMetadata(entry.content?.value)
            ?: throw Exception("Cannot find metadata")
        return buildManga(sourcePath, postId, metadata).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val postId = manga.memo["postId"]?.string ?: fetchPostId(manga.url)

        val entry = fetchFeedEntry(postId)
        val metadata = parseMetadata(entry.content?.value)
            ?: throw Exception("Cannot find metadata")

        // Older metadata lacks series_id; series id matches the blog post id,
        // also present as the ID_<id> label.
        val seriesId = metadata.seriesId
            ?: entry.category.orEmpty()
                .mapNotNull { it.term }
                .firstNotNullOfOrNull { term ->
                    term.removePrefix("ID_").takeIf { it != term && it.isNotBlank() }
                }
            ?: postId

        val sourcePath = "$baseUrl${manga.url}".toHttpUrl().encodedPath

        val chapterList = metadata.chapters
            .orEmpty()
            .mapNotNull { chapter ->
                val chapterNumber = chapter.number ?: chapter.chapterNum
                chapterNumber?.let {
                    ChapterItem(
                        number = it,
                        volume = chapter.volume,
                        title = chapter.title ?: chapter.chapterTitle,
                        updatedAt = chapter.updatedAt ?: chapter.createdAt,
                    )
                }
            }
            .groupBy { "${it.volume}:${formatChapterNumber(it.number)}" }
            .values
            .mapNotNull { duplicates ->
                duplicates.maxByOrNull { Instant.tryParse(it.updatedAt) }
            }
            .reversed()
            .map { item ->
                val chapterNumberText = formatChapterNumber(item.number)
                val chapterTitle = item.title
                    ?.let(::decodeHtmlEntities)
                    ?.trim()
                    ?.takeUnless { autoChapterTitleRegex.matches(it) }
                val chapterName = if (chapterTitle.isNullOrBlank()) {
                    "Chương $chapterNumberText"
                } else {
                    "Chương $chapterNumberText - $chapterTitle"
                }.removeSuffix(" - None")
                SChapter(
                    url = chapterReaderUrl(sourcePath, seriesId, chapterNumberText),
                    name = chapterName,
                    volume = item.volume,
                    number = item.number,
                    dateUpload = Instant.tryParse(item.updatedAt),
                )
            }

        return SMangaUpdate(buildManga(manga.url, postId, metadata), chapterList)
    }

    private val adultGenres = setOf("18+", "Adult", "Smut", "Hentai", "NSFW")

    private fun buildManga(url: String, postId: String, metadata: SeriesMetadataDto): SManga {
        val genres = metadata.tags
            ?.filterNot(::isInternalLabel)
            ?.map(::decodeHtmlEntities)
            .orEmpty()
        return SManga(
            url = url,
            title = decodeHtmlEntities(metadata.title),
            author = metadata.author?.let(::decodeHtmlEntities),
            artist = metadata.artist?.let(::decodeHtmlEntities),
            altTitles = metadata.alternativeTitles.orEmpty().map(::decodeHtmlEntities),
            description = MarkdownDescription.Builder()
                .description(metadata.description?.let(::decodeHtmlEntities))
                .build(),
            thumbnailUrl = metadata.coverImage,
            status = parseStatus(metadata.status),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it in adultGenres }) SManga.ContentRating.Adults else null,
            memo = buildJsonObject { put("postId", JsonPrimitive(postId)) },
        )
    }

    private suspend fun fetchPostId(mangaUrl: String): String {
        val body = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).use { it.body.string() }
        return postIdRegex.find(body)?.groupValues?.getOrNull(1)
            ?: postIdFallbackRegex.find(body)?.groupValues?.getOrNull(1)
            ?: throw Exception("Cannot find post ID")
    }

    private fun parseMetadata(content: String?): SeriesMetadataDto? {
        if (content.isNullOrBlank()) return null

        val jsonString = metadataRegex.find(content)
            ?.groupValues
            ?.getOrNull(1)
            ?: return null

        return try {
            jsonString.parseAs<SeriesMetadataDto>()
        } catch (_: SerializationException) {
            null
        }
    }

    private fun chapterReaderUrl(sourcePath: String, seriesId: String, chapterNumber: String): String {
        val url = "$baseUrl$sourcePath".toHttpUrl().newBuilder()
            .addQueryParameter("ch", chapterNumber)
            .addQueryParameter("sid", seriesId)
            .build()

        return url.toString().removePrefix(baseUrl)
    }

    private fun parseStatus(status: String?): SManga.Status {
        val normalized = status?.lowercase(Locale.ROOT) ?: return SManga.Status.UNKNOWN
        return when {
            "complete" in normalized -> SManga.Status.COMPLETED
            "ongoing" in normalized -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
    }

    private suspend fun fetchFeedEntry(postId: String): FeedEntryDto {
        val url = "$baseUrl/feeds/posts/default/$postId".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "json")
            .build()

        return client.get(url, Fetch.XHR).parseAs<FeedEntryResponseDto>().entry
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val requestUrl = "$baseUrl${chapter.url}".toHttpUrl()
        val chapterNumber = requestUrl.queryParameter("ch") ?: throw Exception("Missing chapter number")
        val seriesId = requestUrl.queryParameter("sid") ?: throw Exception("Missing series ID")

        val chapters = fetchWorkerPosts(seriesId)
            .flatMap { post -> parseDecryptedChapters(post.content) }

        val targetChapter = chapters
            .asSequence()
            .filter { chapter ->
                val number = chapter.number ?: chapter.chapterNum
                number != null && isChapterNumberMatch(number, chapterNumber)
            }
            .maxByOrNull { chapter -> chapter.images?.size ?: 0 }
            ?: return emptyList()

        val imageUrls = targetChapter.images
            .orEmpty()
            .mapNotNull { image -> image.id ?: image.dataUrl }
            .map(::toHighResolutionImageUrl)

        if (imageUrls.isEmpty()) return emptyList()

        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    private fun parseDecryptedChapters(content: String?): List<NodeChapterDto> {
        if (content.isNullOrBlank()) return emptyList()

        val rawPayload = securePayloadRegex.find(content)
            ?.groupValues
            ?.getOrNull(1)
            ?.replace(htmlTagRegex, "")
            ?.replace(whitespaceRegex, "")
            ?: return emptyList()

        val decrypted = ImageDecryptor.decryptPayload(rawPayload)

        return try {
            decrypted.parseAs<List<NodeChapterDto>>()
        } catch (_: SerializationException) {
            decrypted.parseAs<NodeChapterContainerDto>().chapters.orEmpty()
        }
    }

    private val workerApiUrl = "https://seikowo.shimakazevn.workers.dev/api/v1/posts"
    private val workerBlogId = "5099059547407963215"

    private suspend fun fetchWorkerPosts(seriesId: String): List<WorkerPostDto> {
        val listPayload = WorkerListRequestDto(
            action = "list",
            labels = listOf("Data_Node", "Parent_$seriesId"),
            maxResults = 50,
            fetchFields = "items(id,content)",
            blogId = workerBlogId,
        )

        val items = client.post(workerApiUrl, Fetch.XHR, listPayload.toJsonRequestBody())
            .parseAs<WorkerListResponseDto>()
            .items
            .orEmpty()

        if (items.none { it.content.isNullOrBlank() }) {
            return items
        }

        return coroutineScope {
            items.map { post ->
                async {
                    if (!post.content.isNullOrBlank()) {
                        post
                    } else {
                        post.id?.let { fetchWorkerPost(it) }
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun fetchWorkerPost(postId: String): WorkerPostDto? {
        val getPayload = WorkerGetRequestDto(
            action = "get",
            id = postId,
            fetchFields = "id,content",
            blogId = workerBlogId,
        )

        return try {
            client.post(workerApiUrl, Fetch.XHR, getPayload.toJsonRequestBody()).parseAs<WorkerPostDto>()
        } catch (_: SerializationException) {
            null
        }
    }

    private fun isChapterNumberMatch(number: Double, rawChapterNumber: String): Boolean {
        val asDouble = rawChapterNumber.toDoubleOrNull()
        return if (asDouble != null) {
            abs(number - asDouble) < 0.0001
        } else {
            formatChapterNumber(number) == rawChapterNumber
        }
    }

    private fun formatChapterNumber(number: Double): String = number.toString().removeSuffix(".0")

    private fun toHighResolutionImageUrl(url: String): String {
        if (!url.contains("googleusercontent.com", ignoreCase = true)) {
            return url
        }

        val replaced = googleImageSizeSegmentRegex.replace(url, "/s3200-rw/")
        if (replaced != url) {
            return replaced
        }

        return "${url.removeSuffix("/")}/s3200-rw/"
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = fetchCatalogueEntries()
        .flatMap { it.genres }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .sortedBy { it.lowercase(Locale.ROOT) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf(StatusFilter(), SortByFilter())
        val genres = data?.parseAs<List<String>>().orEmpty()
        if (genres.isNotEmpty()) filters += GenreFilter(genres)
        return FilterList(filters)
    }

    private fun decodeHtmlEntities(value: String): String = Parser.unescapeEntities(value, false)

    private val popularDataRegex = Regex(
        """window\.__POPULAR_POST__\s*=\s*JSON\.stringify\(\{[\s\S]*?data\s*:\s*\[(.*?)\]\s*\}\)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val popularItemRegex = Regex(
        """\{[\s\S]*?title\s*:\s*"([^"]+)"[\s\S]*?url\s*:\s*"([^"]+)"[\s\S]*?featuredImage\s*:\s*"([^"]*)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val metadataRegex = Regex(
        """<script[^>]+id=["']seikowo-metadata["'][^>]*>([\s\S]*?)</script>""",
        RegexOption.IGNORE_CASE,
    )

    private val securePayloadRegex = Regex(
        """<[^>]+id=["'](?:post-metadata-secure|seikowo-data-node)["'][^>]*>([\s\S]*?)</(?:script|div)>""",
        RegexOption.IGNORE_CASE,
    )

    private val postIdRegex = Regex(
        """window\.__POSTS__\s*=\s*JSON\.stringify\(\{\s*id:\s*"(\d+)""",
        RegexOption.IGNORE_CASE,
    )

    private val postIdFallbackRegex = Regex(
        """'postId':\s*'(\d+)'""",
        RegexOption.IGNORE_CASE,
    )

    private val autoChapterTitleRegex = Regex(
        """^(?:chương|chap|chapter)\s+\d+(?:\.\d+)?\.?$""",
        RegexOption.IGNORE_CASE,
    )

    private val htmlTagRegex = Regex("""<[^>]*>""")
    private val whitespaceRegex = Regex("""\s+""")
    private val googleImageSizeSegmentRegex = Regex(
        """/s\d+(?:-[a-z0-9]+)?/""",
        RegexOption.IGNORE_CASE,
    )
}
