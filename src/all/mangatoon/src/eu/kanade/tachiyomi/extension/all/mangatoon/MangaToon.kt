package eu.kanade.tachiyomi.extension.all.mangatoon

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Element
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MangaToon : KeiSource() {
    private val urlLang: String get() = when (lang) {
        "zh" -> "cn"
        "pt-BR" -> "pt"
        else -> lang
    }

    private val hasOwnHost: Boolean get() = baseUrl.startsWith("https://$lang.")

    // Some languages have their own host, and the redirect there drops the page number
    private val webUrl: String get() = if (hasOwnHost) baseUrl else "$baseUrl/$urlLang"

    // Page images and covers come from the *-pic hosts, which have no limit
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(1, 1.seconds) { "-pic" !in it.host }

    override suspend fun getPopularMangaList(page: Int): MangasPage = mangaListParse(client.get(listUrl("hot", page), Fetch.DOCUMENT))

    private fun listUrl(path: String, page: Int): HttpUrl = "$webUrl/genre/$path".toHttpUrl().newBuilder()
        .apply { if (page > 1) addQueryParameter("page", (page - 1).toString()) }
        .build()

    private fun mangaListParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("div.genre-content div.items a").map { mangaFromElement(it) }
        val hasNextPage = document.selectFirst("span.next") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val mangas = mangaListParse(client.get(listUrl("new", page), Fetch.DOCUMENT)).mangas
        // This list has no next link, but every page but the last has a full page of entries
        return MangasPage(mangas, mangas.size >= LIST_PAGE_SIZE)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val searchUrl = "$webUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("word", query)
            .build()
        val response = client.get(searchUrl, Fetch.DOCUMENT, ensureSuccess = false)
        // A search without results is a 404
        if (response.code == 404) {
            response.close()
            return MangasPage(emptyList(), false)
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw HttpException(code)
        }
        // Some languages link to their own host (fr.mangatoon.mobi, mangatooncom.vn)
        val mangas = response.asJsoup().select("div.comics-result div.recommend-item:has(a[href*=mangatoon])").map { mangaFromElement(it) }
        return MangasPage(mangas, false)
    }

    private fun mangaFromElement(element: Element): SManga = SManga(
        url = getUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href")),
        title = element.selectFirst("div.content-title, div.recommend-comics-title")!!.text(),
        thumbnailUrl = element.selectFirst("img")!!.absUrl("data-src").replace(POSTER_SUFFIX, ""),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // The language is the _language of the web app's links, else the subdomain or the first part of the path
        if (urlLang !in listOf(url.queryParameter("_language"), url.host.substringBefore('.'), url.pathSegments.first())) return null
        val contentId = CONTENT_ID_REGEX.find(url.toString())?.groupValues?.get(1) ?: return null
        val details = api<DetailDto>("/api/content/detail", contentId) ?: return null
        // The address the lists give the series
        val mangaUrl = when {
            hasOwnHost -> "/$contentId-${details.slug}"
            lang == "zh" -> "/cn/detail/$contentId"
            else -> "/$urlLang/${details.slug}?content_id=$contentId"
        }
        return details.toSManga(mangaUrl).apply { initialized = true }
    }

    // The languages on their own host have no page for a bare id, the web app has one in every language
    override fun getMangaUrl(manga: SManga): String = "$H5_URL/contents/detail/${manga.contentId}?_language=$urlLang"

    // The website cuts later free episodes short and lists no French episodes; the app API has them all
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val contentId = manga.contentId

        return SMangaUpdate(
            manga = { if (fetchDetails) api<DetailDto>("/api/content/detail", contentId)!!.toSManga(manga.url) else manga },
            chapters = {
                if (fetchChapters) {
                    api<List<EpisodeDto>>("/api/content/episodes", contentId)!!
                        .filterNot { it.isFee }
                        .map { it.toSChapter(urlLang, contentId) }
                        .reversed()
                } else {
                    chapters
                }
            },
        )
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (contentId, episodeId) = chapter.url.split("/").takeLast(2)
        return "$H5_URL/cartoons/watch/$contentId/$episodeId?_language=$urlLang"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = api<List<PictureDto>>("/api/cartoons/pictures", chapter.url.substringAfterLast("/"))
        .orEmpty()
        .mapNotNull { it.imageUrl }
        .mapIndexed { i, url -> Page(i, imageUrl = url) }

    // The calls of h5.mangatoon.mobi, signed like its script does
    private suspend inline fun <reified T> api(path: String, id: String): T? {
        val query = sortedMapOf(
            "id" to id,
            "_" to Clock.System.now().epochSeconds.toString(),
            "_language" to urlLang,
            "_platform" to "web",
            "_preference" to "girl",
            "_v" to "3.07.00",
            "_webp" to "false",
        ).entries.joinToString("&") { "${it.key}=${it.value}" }
        val sign = (path + query + SIGN_KEY).md5().toHexString()
        return client.get("$API_URL$path?sign=$sign&$query", Fetch.XHR.from("$H5_URL/")).parseAs<DataDto<T>>().data
    }

    private val SManga.contentId: String
        get() = CONTENT_ID_REGEX.find(url)!!.groupValues[1]

    companion object {
        private const val API_URL = "https://sg.mangatoon.mobi"

        private const val H5_URL = "https://h5.mangatoon.mobi"

        private const val SIGN_KEY = "66c10a61bd916c23f3b33810d3785d17"

        private const val LIST_PAGE_SIZE = 18

        // The "new", "up" and "end" badges drawn on covers
        private val POSTER_SUFFIX = """-poster\w+$""".toRegex()

        // Series links: /en/<slug>?content_id=<id>, /cn/detail/<id>, or /<id>-<slug> on fr.mangatoon.mobi
        // Chapter links: /en/watch/<id>/<chapter id>
        private val CONTENT_ID_REGEX = """(?:content_id=|/detail/|/watch/|^/|\.mobi/)(\d+)""".toRegex()
    }
}
