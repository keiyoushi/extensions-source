package eu.kanade.tachiyomi.extension.id.mikoroku

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.firestore.Firestore
import keiyoushi.firestore.FirestoreDocument
import keiyoushi.firestore.ListenTarget
import keiyoushi.firestore.structuredQuery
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
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import kotlin.time.Instant

@Source
abstract class MikoRoku : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::imageProxyInterceptor)
        .rateLimit(3)

    private val firestore = Firestore(FIREBASE_PROJECT, apiKey = FIREBASE_API_KEY, appId = FIREBASE_APP_ID, client = { client }, headers = { headers })

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(fetchCatalog().sortedByDescending { it.rating ?: 0.0 }.map { it.toSManga() }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val type = filters.firstInstanceOrNull<TypeFilter>()?.selected
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected
        val entries = fetchCatalog()
            .filter { it.title!!.contains(query, ignoreCase = true) || it.altTitle.orEmpty().contains(query, ignoreCase = true) }
            .filter { type == null || it.isNsfw == (type == "hentai") }
            .filter { genre == null || it.genres.orEmpty().any { tag -> tag.equals(genre, ignoreCase = true) } }
        val sorted = when (filters.firstInstanceOrNull<SortFilter>()?.selected) {
            "az" -> entries.sortedBy { it.title!!.lowercase() }
            "za" -> entries.sortedByDescending { it.title!!.lowercase() }
            else -> entries.sortedByDescending { it.updatedAt ?: 0L }
        }
        return MangasPage(sorted.map { it.toSManga() }, false)
    }

    // The site's catalog snapshot with the series Firestore changed since it was exported
    private suspend fun fetchCatalog(): List<MangaDto> {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("api/catalog/metadata").build()
        val catalog = client.get(url, Fetch.XHR).parseAs<CatalogDto>()
        val changed = listen(
            listOf(updatedSince("updatedAt", catalog.exportedAtMs), updatedSince("metadataUpdatedAt", catalog.exportedAtMs)),
        ).map { it.toManga() }
        // Deletion markers hide a series until it is updated again
        val deleted = changed.filter { it.deletedSlug != null }.associate { it.deletedSlug to (it.updatedAt ?: 0L) }
        return (catalog.manga + changed)
            .associateBy { it.slug }
            .values
            .filter { it.title != null && it.isDraft != true && !it.isNovel }
            .filter { manga -> deleted[manga.slug]?.let { (manga.updatedAt ?: 0L) > it } ?: true }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // Links from either mirror
        val siteName = baseUrl.toHttpUrl().host.substringBeforeLast('.')
        if (url.host.removePrefix("www.").substringBeforeLast('.') != siteName || url.pathSegments.firstOrNull() !in setOf("series", "manga")) return null
        return fetchManga(url.pathSegments.getOrNull(1) ?: return null).toSManga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = fetchManga(manga.url)
        return SMangaUpdate(details.toSManga()) { if (fetchChapters) fetchChapterList(details) else chapters }
    }

    // The site's series page falls back to the catalog while the detail API answers 502
    private suspend fun fetchManga(slug: String): MangaDto {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("api/manga").addPathSegment(slug).build()
        val response = client.get(url, Fetch.XHR, ensureSuccess = false)
        if (!response.isSuccessful) {
            response.close()
            if (response.code != 502) throw HttpException(response.code)
            return fetchCatalog().firstOrNull { it.slug == slug } ?: throw Exception("Manga tidak ditemukan")
        }
        return response.parseAs()
    }

    // The site's default list: SV1 (Blogger) rows, then Firestore rows for the numbers SV1 lacks
    private suspend fun fetchChapterList(manga: MangaDto): List<SChapter> = coroutineScope {
        val firestoreRows = async { fetchFirestoreChapters(manga.slug) }
        val blogger = fetchBloggerChapters(manga)
        val firestoreChapters = firestoreRows.await()
        // The site's reader opens a chapter's Firestore pages when it has them
        val firestorePages = firestoreChapters.filter { it.hasImages }.associate { it.number to it.chapterId }
        (blogger + firestoreChapters)
            .distinctBy { it.number }
            .sortedByDescending { it.number.toDouble() }
            .map { it.toSChapter(manga.slug, firestorePages[it.number] ?: it.chapterId) }
    }

    private suspend fun fetchBloggerChapters(manga: MangaDto): List<ChapterRow> {
        val url = BLOGGER_FEED.toHttpUrl().newBuilder()
            .addQueryParameter("alt", "json")
            .addQueryParameter("max-results", "500")
            .addQueryParameter("q", manga.title!!)
            .build()
        // The site matches posts on its title or slug, ignoring keys under 8 characters
        val seriesKeys = listOf(manga.title, manga.slug).map { it.searchKey() }.filter { it.length >= 8 }
        // The site loads the feed as JSONP
        return client.get(url, Fetch.SCRIPT).parseAs<BloggerFeedDto>().feed.entry
            .filter { entry -> entry.title.text.searchKey().let { title -> seriesKeys.any(title::contains) } }
            .mapNotNull { entry ->
                val number = entry.chapterNumber() ?: return@mapNotNull null
                ChapterRow(number, "Chapter $number", Instant.tryParse(entry.updated.text), postId = entry.postId)
            }
    }

    private suspend fun fetchFirestoreChapters(slug: String): List<ChapterRow> {
        val documents = listen(listOf(collection(slug, "chapterLinks"), collection(slug, "chapters")))
        val chapterDocs = documents.filter { "/chapters/" in it.name }
            .associate { it.id to it.fieldsAs<ChapterDocDto>() }
            .filterValues { it.isDraft != true }
        val links = documents.filter { "/chapterLinks/" in it.name }
            .map { it.id to it.fieldsAs<ChapterLinkDto>() }
            .filter { it.second.isDraft != true }
        // The site's fallbacks: number from num, chapterId or the document id; title "Chapter N"
        return if (links.isNotEmpty()) {
            links.mapNotNull { (id, link) ->
                val chapterId = link.chapterId?.content ?: id
                val number = (link.num?.content ?: chapterId).toChapterNumber() ?: return@mapNotNull null
                ChapterRow(number, link.title ?: "Chapter $number", link.time.toEpochMillis(), chapterId = chapterId, hasImages = chapterDocs[chapterId]?.imageUrls().orEmpty().isNotEmpty())
            }
        } else {
            chapterDocs.mapNotNull { (id, chapter) ->
                val number = (chapter.title?.let(::findChapterNumber) ?: id.toChapterNumber()) ?: return@mapNotNull null
                ChapterRow(number, chapter.title ?: "Chapter $number", chapter.time.toEpochMillis(), chapterId = id, hasImages = chapter.imageUrls().isNotEmpty())
            }
        }
    }

    private fun JsonPrimitive?.toEpochMillis(): Long = this?.longOrNull ?: Instant.tryParse(this?.contentOrNull)

    override val supportsRelatedMangas = true

    // The site's Recommendations: most shared genres, ties in FNV-1a order of "<slug>:<other slug>"
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val catalog = fetchCatalog()
        val current = catalog.firstOrNull { it.slug == manga.url }
        val genres = current?.genres.orEmpty().mapTo(mutableSetOf()) { it.trim().lowercase() }
        val titleKey = (current?.title ?: manga.title).searchKey()
        return catalog
            .distinctBy { it.title!!.searchKey() }
            .filter { it.slug != manga.url && it.title!!.searchKey() != titleKey }
            .sortedWith(
                compareByDescending<MangaDto> { other -> other.genres.orEmpty().count { it.lowercase() in genres } }
                    .thenBy { fnv1a("${manga.url}:${it.slug}") }
                    .thenBy { it.slug },
            )
            .take(12)
            .map { it.toSManga() }
    }

    private fun fnv1a(text: String): UInt = text.fold(0x811c9dc5.toInt()) { hash, char -> (hash xor char.code) * 0x01000193 }.toUInt()

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/manga/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val slug = chapter.url.substringBefore('/')
        val images = chapter.memo["chapterId"]?.stringOrNull?.let { chapterId ->
            listen(listOf(ListenTarget.document("manga/$slug/chapters/$chapterId")))
                .singleOrNull()
                ?.fieldsAs<ChapterDocDto>()
                ?.imageUrls()
        } ?: chapter.memo["postId"]?.stringOrNull?.let { postId ->
            val url = BLOGGER_FEED.toHttpUrl().newBuilder()
                .addPathSegment(postId)
                .addQueryParameter("alt", "json")
                .build()
            val content = client.get(url, Fetch.SCRIPT).parseAs<BloggerPostDto>().entry.content.text
            Jsoup.parseBodyFragment(content, BLOGGER_FEED).select("img[src]").map { it.absUrl("src") }
        } ?: throw Exception("Muat ulang daftar chapter")
        return images.mapIndexed { index, url -> Page(index, imageUrl = url.toFullSize()) }
    }

    // Full-size Google-hosted originals, as the site's reader requests them
    private fun String.toFullSize(): String {
        if (toHttpUrlOrNull()?.host?.endsWith("googleusercontent.com") != true) return this
        return replaceFirst(IMAGE_PATH_SIZE_REGEX, "/s0/").replaceFirst(IMAGE_PARAM_SIZE_REGEX, "=s0")
    }

    // The site's reader loads Google-throttled images through images.weserv.nl
    private fun imageProxyInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.request.url.host != "www.google.com" || !response.request.url.encodedPath.startsWith("/sorry")) return response
        response.close()
        val proxied = "https://images.weserv.nl/".toHttpUrl().newBuilder()
            .addQueryParameter("url", request.url.toString())
            .build()
        return chain.proceed(request.newBuilder().url(proxied).build())
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = fetchCatalog()
        .flatMap { it.genres.orEmpty() }
        .distinctBy { it.lowercase() }
        .sorted()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            TypeFilter(),
            data?.parseAs<List<String>>()?.takeIf { it.isNotEmpty() }?.let(::GenreFilter),
        ),
    )

    // Firestore through the web SDK's Listen channel (its REST API answers 429)
    private suspend fun listen(targets: List<ListenTarget>): List<FirestoreDocument> = try {
        firestore.listen(targets)
    } catch (e: IOException) {
        throw Exception(LOAD_ERROR, e)
    }

    private fun updatedSince(field: String, since: Long) = ListenTarget.query(
        "",
        structuredQuery("manga") {
            where(gt(field, since))
            orderBy(field)
            orderBy("__name__")
        },
    )

    private fun collection(slug: String, collectionId: String) = ListenTarget.query("manga/$slug", structuredQuery(collectionId) { orderBy("__name__") })

    private fun FirestoreDocument.toManga(): MangaDto = JsonObject(fields + ("slug" to JsonPrimitive(id))).parseAs()

    private fun ChapterRow.toSChapter(slug: String, pagesChapterId: String?) = SChapter.create().apply {
        url = "$slug/${this@toSChapter.number}"
        name = this@toSChapter.name
        number = this@toSChapter.number.toDouble()
        dateUpload = date
        memo = buildJsonObject {
            if (pagesChapterId != null) put("chapterId", pagesChapterId) else put("postId", postId)
        }
    }

    private class ChapterRow(
        val number: String,
        val name: String,
        val date: Long,
        val chapterId: String? = null,
        val postId: String? = null,
        val hasImages: Boolean = false,
    )

    private fun BloggerEntry.chapterNumber(): String? = findChapterNumber(title.text)
        ?: link.firstOrNull { it.rel == "alternate" }?.href?.let { CHAPTER_URL_REGEX.find(it)?.groupValues?.get(1)?.toChapterNumber() }

    // The site's order: "Chapter N", "第N話", "#N", then the last number
    private fun findChapterNumber(title: String): String? {
        val match = CHAPTER_TITLE_REGEX.find(title)
            ?: JAPANESE_CHAPTER_REGEX.find(title)
            ?: HASH_CHAPTER_REGEX.find(title)
            ?: NUMBER_REGEX.findAll(title).lastOrNull()
        return match?.groupValues?.get(1)?.toChapterNumber()
    }

    private fun String.toChapterNumber(): String? = replace(NUMBER_SEPARATOR_REGEX, ".").toDoubleOrNull()?.toString()?.removeSuffix(".0")

    private fun String.searchKey() = lowercase().replace(NON_ALPHANUMERIC_REGEX, "")

    companion object {
        private const val FIREBASE_PROJECT = "mikoroku"
        private const val FIREBASE_API_KEY = "AIzaSyAi8z8oGGNJSNe87UVWh3FagJZSy_uhuoI"
        private const val FIREBASE_APP_ID = "1:271920446600:web:974b11c707ebc11a7bf33d"
        private const val LOAD_ERROR = "Server tidak merespons, coba lagi"
        private const val BLOGGER_FEED = "https://www.mikodrive.my.id/feeds/posts/default"
        private val CHAPTER_TITLE_REGEX = """(?:chapters?|ch\.?|chap\.?|ep\.?|episode)\s*[:\-]?\s*(\d+(?:[.,．]\d+)?)""".toRegex(RegexOption.IGNORE_CASE)
        private val JAPANESE_CHAPTER_REGEX = """第\s*(\d+(?:[.,．]\d+)?)""".toRegex()
        private val HASH_CHAPTER_REGEX = """#\s*(\d+(?:[.,．]\d+)?)""".toRegex()
        private val NUMBER_REGEX = """(\d+(?:[.,．]\d+)?)""".toRegex()
        private val CHAPTER_URL_REGEX = """(?:chapter|ch)[_-]?(\d+(?:[.\-]\d+)?)""".toRegex(RegexOption.IGNORE_CASE)
        private val NUMBER_SEPARATOR_REGEX = """[,_．\-]""".toRegex()
        private val NON_ALPHANUMERIC_REGEX = """[^a-z0-9]""".toRegex()
        private val IMAGE_PATH_SIZE_REGEX = """/(?:s\d+(?:-c)?|w\d+-h\d+(?:-[a-z0-9-]+)?)/""".toRegex(RegexOption.IGNORE_CASE)
        private val IMAGE_PARAM_SIZE_REGEX = """=(?:s\d+(?:-c)?|w\d+-h\d+)(?:-[a-z0-9-]+)?(?=$|[?#])""".toRegex(RegexOption.IGNORE_CASE)
    }
}
