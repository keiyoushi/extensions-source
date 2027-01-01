package eu.kanade.tachiyomi.extension.en.getcomics

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.pdf.PdfReader
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

@Source
abstract class GetComics : KeiSource() {

    override val supportsLatest = false

    private val pdfReader = PdfReader(this) { url -> client.get(url, Fetch.DOCUMENT.fromFilePage(url), NO_STORE) }

    private val archiveReader = ArchiveReader { url, range ->
        val rangeHeaders = headersBuilder().set("Range", "bytes=${range.first}-${range.last}").build()
        client.get(url, rangeHeaders, Fetch.DOCUMENT.fromFilePage(url), NO_STORE, ensureSuccess = false)
    }

    private val linkClient by lazy { client.newBuilder().followRedirects(false).build() }

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == baseUrl.toHttpUrl().host }
        .addInterceptor(ArchivePageInterceptor())
        .addInterceptor(pdfReader)
        .addInterceptor(PixeldrainInterceptor())
        .addInterceptor(FileServerInterceptor())
        .apply {
            // The app fails a challenge the user has to tap before FileServerInterceptor sees it
            val cloudflare = interceptors().first { it.javaClass.simpleName == "CloudflareInterceptor" }
            interceptors().remove(cloudflare)
            addInterceptor { chain -> if (chain.request().url.host == CHECKED_HOST) chain.proceed(chain.request()) else cloudflare.intercept(chain) }
        }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = coroutineScope {
        val tags = async { if (page == 1 && query.isNotEmpty()) searchTags(query) else emptyList() }
        val url = apiUrl("posts").apply {
            addQueryParameter("categories", filters.firstInstanceOrNull<CategoryFilter>()?.selected ?: COMIC_CATEGORIES)
            filters.firstInstanceOrNull<PublisherFilter>()?.selected?.let { addQueryParameter("tags", it) }
            addQueryParameter("tags_exclude", WEEKLY_PACK_TAG.toString())
            addQueryParameter("page", page.toString())
            addQueryParameter("per_page", "30")
            addQueryParameter("_fields", "id,title,tags,jetpack_featured_media_url")
            if (query.isNotEmpty()) {
                addQueryParameter("search", query)
                addQueryParameter("orderby", "relevance")
            }
        }.build()
        val response = client.get(url, Fetch.XHR)
        val hasNextPage = page < response.totalPages
        val posts = response.parseAs<List<PostDto>>()
        // Only the tags of these posts, which also have a cover for them
        val series = tags.await().mapNotNull { tag -> posts.filter { tag.id in it.tags }.ifEmpty { null }?.let(tag::toSManga) }
        MangasPage(series + posts.map { it.toSManga() }, hasNextPage)
    }

    private suspend fun searchTags(query: String): List<TagDto> {
        val url = apiUrl("tags")
            .addQueryParameter("search", query)
            .addQueryParameter("orderby", "count")
            .addQueryParameter("order", "desc")
            .addQueryParameter("per_page", "50")
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<TagDto>>().filter { it.isSeries }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val (section, slug) = url.pathSegments.takeIf { it.size >= 2 && it[1].isNotEmpty() } ?: return null
        return when (section) {
            "tag" -> getTag(slug)?.let { tag -> tag.toSManga(getTagPosts(tag, 1).second) }
            "dc", "marvel", "other-comics" -> getFullPosts { addQueryParameter("slug", slug) }.second.firstOrNull()?.toSMangaDetails()
            else -> null
        }?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = when (val slug = manga.tagSlug) {
        null -> "$baseUrl/?p=${manga.url}"
        else -> "$baseUrl/tag/$slug/"
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/?p=${chapter.url.substringBefore('/')}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.tagSlug
        if (slug == null) {
            val post = getPost(manga.url)
            return SMangaUpdate(post.toSMangaDetails(), post.toSChapters())
        }

        val tag = getTag(slug) ?: throw Exception("This tag is no longer on GetComics")
        val (pages, posts) = getTagPosts(tag, 1)
        return SMangaUpdate(tag.toSManga(posts)) {
            val rest = coroutineScope {
                (2..pages).map { page -> async { getTagPosts(tag, page).second } }.awaitAll()
            }
            (posts + rest.flatten()).flatMap { it.toSChapters(tag = true) }
        }
    }

    private suspend fun getTag(slug: String): TagDto? {
        val url = apiUrl("tags").addQueryParameter("slug", slug).build()
        return client.get(url, Fetch.XHR).parseAs<List<TagDto>>().firstOrNull()
    }

    private suspend fun getTagPosts(tag: TagDto, page: Int) = getFullPosts {
        addQueryParameter("tags", tag.id.toString())
        addQueryParameter("tags_exclude", WEEKLY_PACK_TAG.toString())
        addQueryParameter("per_page", "100")
        addQueryParameter("page", page.toString())
    }

    private suspend fun getPost(id: String): PostDto = getFullPosts { addQueryParameter("include", id) }.second.firstOrNull()
        ?: throw Exception("This post is no longer on GetComics")

    /** The number of pages, and the posts of this one with their content and terms. */
    private suspend fun getFullPosts(block: HttpUrl.Builder.() -> Unit): Pair<Int, List<PostDto>> {
        val url = apiUrl("posts").apply {
            addQueryParameter("_embed", "wp:term")
            addQueryParameter("_fields", "id,title,tags,date_gmt,content,jetpack_featured_media_url,_links,_embedded")
            block()
        }.build()
        val response = client.get(url, Fetch.XHR, NO_STORE)
        return response.totalPages to response.parseAs()
    }

    private fun apiUrl(route: String) = "$baseUrl/wp-json/wp/v2/$route".toHttpUrl().newBuilder()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (postId, index) = chapter.url.split('/')
        // The links are encrypted anew on each request
        val download = getPost(postId).downloads().getOrNull(index.toInt())
            ?: throw Exception("This download is gone, refresh the chapter list")
        val file = openFirst(download.links)
        if (file.isPdf) return pdfReader.getPageList(file.url)
        return archiveReader.pages(file).ifEmpty { throw Exception("No readable pages in this file, open the post in WebView to download it") }
            .mapIndexed { pageIndex, imageUrl -> Page(pageIndex, imageUrl = imageUrl) }
    }

    /** The file from the first of its [links] that works, and from the server with a Cloudflare check only if no other does. */
    private suspend fun openFirst(links: List<String>): RemoteFile {
        var checkedUrl: HttpUrl? = null
        var failure: IOException? = null
        for (link in links) {
            try {
                val url = resolve(link) ?: continue
                if (url.host != CHECKED_HOST) return archiveReader.open(url)
                checkedUrl = url
            } catch (e: IOException) {
                failure = e
            }
        }
        return archiveReader.open(checkedUrl ?: throw failure ?: IOException("None of the links to this file work, open the post in WebView"))
    }

    /** The file a download link of the site leads to, null if nowhere. */
    private suspend fun resolve(link: String): HttpUrl? {
        // Older posts have http links
        val url = link.toHttpUrl().newBuilder().scheme("https").build()
        val response = linkClient.get(url, Fetch.DOCUMENT, NO_STORE, ensureSuccess = false)
        response.close()
        if (response.code == HTTP_TOO_MANY_REQUESTS) throw HttpException(response.code)
        val target = response.header("Location")?.let(url::resolve) ?: return null
        return if (target.host == PIXELDRAIN_HOST) "https://$PIXELDRAIN_HOST/api/file/${target.pathSegments.last()}".toHttpUrl() else target
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .fetch(Fetch.IMAGE.fromFilePage(page.imageUrl!!.toHttpUrl()))
        .build()

    // Pixeldrain only serves a file to its own page
    private fun Fetch.fromFilePage(url: HttpUrl) = if (url.host == PIXELDRAIN_HOST) from("https://$PIXELDRAIN_HOST/u/${url.pathSegments.last()}") else this

    override fun getFilterList(data: JsonElement?) = FilterList(CategoryFilter(), PublisherFilter())
}

private val SManga.tagSlug get() = url.substringAfter(TAG_PREFIX, "").ifEmpty { null }

private val Response.totalPages get() = header("X-WP-TotalPages")!!.toInt()

private val NO_STORE = CacheControl.Builder().noStore().build()

private const val HTTP_TOO_MANY_REQUESTS = 429
