package eu.kanade.tachiyomi.extension.all.nsfwalbum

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import kotlinx.serialization.json.JsonArray
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException

@Source
abstract class NSFWalbum : KeiSource() {

    override val supportsLatest = false

    override val supportsRelatedMangas = true

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::imageProxyInterceptor)

    // The site's pages are all no-referrer, and ImageTwist answers a Referer with its error image
    override fun Headers.Builder.configureHeaders() = removeAll("Referer")

    override suspend fun getPopularMangaList(page: Int) = getFeed("", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isEmpty()) return getPopularMangaList(page)
        val searchUrl = siteUrl("search").newBuilder().addPathSegment(query).build()
        return getSearchFeed(searchUrl, page)
    }

    // The site's search page sends its own path segment, still encoded, as the feed query
    private suspend fun getSearchFeed(searchUrl: HttpUrl, page: Int) = getFeed("search=${searchUrl.encodedPathSegments[1]}", page)

    private suspend fun getFeed(queryString: String, page: Int): MangasPage {
        val url = siteUrl("backend.php").newBuilder()
            .addQueryParameter("queryString", queryString)
            .addQueryParameter("prev_items", "4")
            .addQueryParameter("p", page.toString())
            .build()
        val document = client.get(url, Fetch.XHR).asJsoup()
        val mangas = document.select("figure.video_figure").map { card ->
            val link = card.selectFirst(".video_name a")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().pathSegments[1],
                title = link.text(),
                thumbnailUrl = card.selectFirst("img.thumbPhoto")?.attrOrNull("abs:src"),
            )
        }
        // Past the last page the feed answers with an empty body
        return MangasPage(mangas, mangas.isNotEmpty())
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != siteHost || url.pathSegments.size < 2 || url.pathSegments[0] != "search") return super.getMangasByUrl(url, page)
        return getSearchFeed(url, page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != siteHost || url.pathSegments.size < 2) return null
        val albumId = when (url.pathSegments[0]) {
            "album" -> url.pathSegments[1]
            "photo" -> client.get(siteUrl("photo", url.pathSegments[1]), Fetch.DOCUMENT).asJsoup()
                .selectFirst(".photoContainer a[href*=/album/]")?.absUrl("href")?.toHttpUrl()?.pathSegments?.get(1) ?: return null
            else -> return null
        }
        return getMangaUpdate(SManga(url = albumId, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = siteUrl("album", manga.url).toString()

    override fun getChapterUrl(chapter: SChapter) = siteUrl("album", chapter.url).toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getAlbum(manga.url)
        val studio = document.selectFirst(".models a")
        val photoCount = document.select(".album a[href*=/photo/]").size
        val details = SManga(
            url = manga.url,
            title = document.selectFirst(".gallery_name h6")!!.text(),
            author = studio?.text(),
            description = MarkdownDescription.Builder()
                .info("$photoCount photos")
                .links(listOfNotNull(studio?.let { it.text() to it.absUrl("href") }), "Studio")
                .build(),
            thumbnailUrl = document.selectFirst("meta[property=og:image]")?.attrOrNull("content"),
            status = SManga.Status.COMPLETED,
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
        return SMangaUpdate(details, listOf(SChapter(url = manga.url, name = "Album")))
    }

    // A removed album redirects to the home page
    private suspend fun getAlbum(albumId: String): Document {
        val response = client.get(siteUrl("album", albumId), Fetch.DOCUMENT)
        if (response.request.url.pathSegments[0] != "album") {
            response.close()
            throw Exception("This album was removed from the site, migrate or remove it")
        }
        return response.asJsoup()
    }

    override suspend fun getRelatedMangaList(manga: SManga) = getFeed("album=${manga.url}", 1).mangas

    override suspend fun getPageList(chapter: SChapter): List<Page> = getAlbum(chapter.url).select(".album a[href*=/photo/]").mapIndexed { index, link ->
        Page(index, url = link.absUrl("href"))
    }

    // The site's photo viewer: its page holds a per-photo token, the feed turns that into the image url
    override suspend fun getImageUrl(page: Page): String {
        val photoId = page.url.toHttpUrl().pathSegments[1]
        val viewerUrl = siteUrl("iframe_image.php").newBuilder().addQueryParameter("id", photoId).build()
        val viewer = client.get(viewerUrl, Fetch.DOCUMENT).body.string()
        val (token, keyText) = SPIRIT_REGEX.find(viewer)!!.destructured
        val key = keyText.toInt()
        val spirit = CharArray(token.length) { (token[it].code xor key).toChar() }.concatToString()
        val url = siteUrl("backend.php").newBuilder()
            .addQueryParameter("spirit", spirit)
            .addQueryParameter("photo", photoId)
            .build()
        val imageUrl = client.get(url, Fetch.XHR).parseAs<JsonArray>()[0].string
        val proxyUrl = siteUrl("imageProxy.php").newBuilder()
            .addQueryParameter("photoId", photoId)
            .addQueryParameter("spirit", spirit)
            .build()
        return imageUrl.toHttpUrl().newBuilder().fragment(proxyUrl.toString()).build().toString()
    }

    // The site's viewer loads a photo its host fails to serve through the site's own image proxy
    private fun imageProxyInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val proxyUrl = request.url.fragment?.toHttpUrlOrNull() ?: return chain.proceed(request)
        val response = try {
            chain.proceed(request)
        } catch (_: IOException) {
            null
        }
        if (response != null && response.isSuccessful && response.body.contentType()?.type == "image") return response
        response?.close()
        return chain.proceed(request.newBuilder().url(proxyUrl).build())
    }

    private val siteHost get() = baseUrl.toHttpUrl().host

    private fun siteUrl(vararg segments: String): HttpUrl = baseUrl.toHttpUrl().newBuilder().apply {
        segments.forEach(::addPathSegment)
    }.build()

    companion object {
        private val SPIRIT_REGEX = Regex("""\("([0-9a-f|]+)",\s*(\d+)\)""")
    }
}
