package eu.kanade.tachiyomi.multisrc.qtcms

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.io.encoding.Base64

/** Sites made with qingtiancms, "qTcms" in their scripts. */
abstract class QTcms : KeiSource() {

    protected val mobileUrl get() = baseUrl.replace("://www.", "://m.")

    protected abstract val searchPath: String

    /** The site to read the category lists from. */
    protected open val categoryUrl get() = baseUrl

    protected abstract val categories: List<Pair<String, String>>

    protected abstract val chapterSelector: String

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::retryRefused)

    // The image hosts refuse some of the first requests, then accept the same ones a moment later
    private fun retryRefused(chain: Interceptor.Chain): Response {
        var response = chain.proceed(chain.request())
        repeat(3) { attempt ->
            if (response.code != 415) return response
            response.close()
            Thread.sleep(500L * (attempt + 1))
            response = chain.proceed(chain.request())
        }
        return response
    }

    override suspend fun getPopularMangaList(page: Int) = getRanking("zaixian_hit")

    override suspend fun getLatestMangaList(page: Int) = getRanking("zaixian_recent")

    // Both rankings have a single page
    private suspend fun getRanking(name: String): MangasPage {
        val cards = client.get("$mobileUrl/kanmanhua/$name.html", Fetch.DOCUMENT).asJsoup().select(".itemBox")
        val mangas = cards.map {
            val link = it.selectFirst("a.title")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                title = link.text(),
                thumbnailUrl = it.selectFirst("img")?.coverUrl(),
            )
        }
        return MangasPage(mangas, hasNextPage = false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/$searchPath".toHttpUrl().newBuilder()
                .addQueryParameter("key", query.trim())
                .addQueryParameter("page", page.toString())
                .build()
            return parseSearch(client.get(url, Fetch.DOCUMENT).asJsoup())
        }

        val slug = filters.firstInstanceOrNull<CategoryFilter>()?.slug ?: return getPopularMangaList(page)
        val file = if (page > 1) "$page.html" else ""
        return parseCategory(client.get("$categoryUrl/kanmanhua/$slug/$file", Fetch.DOCUMENT).asJsoup())
    }

    protected abstract fun parseSearch(document: Document): MangasPage

    protected open fun parseCategory(document: Document) = parseSearch(document)

    // The image host resizes covers to what follows the "@!"
    protected fun Element.coverUrl() = absUrl("src").substringBefore("@!")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host && url.host != mobileUrl.toHttpUrl().host) return null
        val slug = SLUG_REGEX.find(url.encodedPath)?.groupValues?.get(1) ?: return null
        val manga = SManga(url = "/kanmanhua/$slug/", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getSeries(manga)
        return SMangaUpdate(parseDetails(document, manga.url), document.select(chapterSelector).map { it.toSChapter() })
    }

    protected suspend fun getSeries(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    protected abstract fun parseDetails(document: Document, url: String): SManga

    protected fun parseStatus(status: String?) = when (status) {
        "连载中" -> SManga.Status.ONGOING
        "已完结", "完结" -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    private fun Element.toSChapter(): SChapter {
        val name = text()
        val volume = VOLUME_REGEX.find(name)?.groupValues?.get(1)?.toInt()
        val number = NUMBER_REGEX.find(name)?.groupValues?.get(1)?.toDouble()
        return SChapter(
            url = absUrl("href").toHttpUrl().encodedPath,
            name = name,
            volume = volume,
            number = when {
                number != null -> number
                // Volumes and extras have a count of their own
                volume != null || "番外" in name -> null
                else -> Double.NaN
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val html = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).body.string()
        val encoded = IMAGES_REGEX.find(html)?.groupValues?.get(1) ?: throw Exception("找不到图片列表，页面结构可能已更改")
        val images = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(encoded).decodeToString()
        if ("+http://" in images || "+https://" in images) throw Exception("该章节已下架")

        // The site takes one of the newer hosts at random, the id keeps a page's address the same
        val id = CHAPTER_ID_REGEX.find(html)!!.groupValues[1].toLong()
        val host = if (id > 542724) IMAGE_HOSTS[(id % IMAGE_HOSTS.size).toInt()] else "https://mhpic6.tgmhfc.uk"

        return images.split("\$qingtiandy\$").filter { it.isNotBlank() }.mapIndexed { index, path ->
            val imageUrl = when {
                path.startsWith("http") -> path
                path.startsWith("/") -> host.toHttpUrl().newBuilder().addPathSegments(path.substring(1)).build().toString()
                else -> "$baseUrl/statics/pic/".toHttpUrl().newBuilder().addQueryParameter("p", path).build().toString()
            }
            Page(index, imageUrl = imageUrl)
        }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("搜索时忽略分类"),
        CategoryFilter(categories),
    )

    companion object {
        private val SLUG_REGEX = Regex("""^/kanmanhua/([^/.]+)(?:/|$)""")
        private val VOLUME_REGEX = Regex("""(\d+)卷""")
        private val NUMBER_REGEX = Regex("""(\d+(?:\.\d+)?)[话話回]""")
        private val IMAGES_REGEX = Regex("""qTcms_S_m_murl_e\s*=\s*"([^"]+)"""")
        private val CHAPTER_ID_REGEX = Regex("""qTcms_S_p_id\s*=\s*"(\d+)"""")
        private val IMAGE_HOSTS = listOf(
            "https://mhpic5er.tgmhfc.uk",
            "https://mhpic789-5.tgmhfc.uk",
            "https://mhpic7fr.tgmhfc.uk",
            "https://mhpicwt.tgmhfc.uk",
            "https://mhpicwx.tgmhfc.uk",
        )
    }
}
