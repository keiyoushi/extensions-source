package eu.kanade.tachiyomi.extension.zh.guoman8

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.unpacker.Unpacker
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
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Guoman8 : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == baseUrl.toHttpUrl().host }
        .addInterceptor(::passCookieCheck)

    // Once busy, the site answers 403 with a cookie and a script that reloads the page
    private fun passCookieCheck(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != 403 || "window.location.href" !in response.peekBody(1024).string()) return response
        response.close()
        return chain.proceed(chain.request())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList("list", "order-hits-p-$page")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("list", "order-addtime-p-$page")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) return getMangaList("search", "q_${query.trim()}-p-$page")

        val parts = filters.filterIsInstance<SelectFilter>().map { it.selected }.filter { it.isNotEmpty() }
        return getMangaList("list", "${parts.joinToString("-")}-p-$page")
    }

    private suspend fun getMangaList(type: String, options: String): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegment(type).addPathSegment(options).build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("#contList a.bcover, .book-result a.bcover").map { card ->
            SManga(
                url = card.absUrl("href").toHttpUrl().pathSegments.first(),
                title = card.attr("title"),
                thumbnailUrl = card.selectFirst("img")?.let { it.attrOrNull("data-src") ?: it.attr("src") }?.toCoverUrl(),
            )
        }
        return MangasPage(mangas, document.selectFirst(".pager a:contains(下一页)") != null)
    }

    // The host of the older covers is gone, another one of the site has the same files
    private fun String.toCoverUrl() = replace("i.mangagod.com", "img.guoman8.cc").toHttps()

    private fun String.toHttps() = replaceFirst("http://", "https://")

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain()) return null
        val id = url.pathSegments.first().toIntOrNull() ?: return null
        return getMangaUpdate(SManga(url = id.toString(), title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters(manga.url))
    }

    private fun Document.toSManga(id: String): SManga {
        val region = links("漫画地区").firstOrNull()
        return SManga(
            url = id,
            title = selectFirst(".book-title h1")!!.text(),
            altTitles = links("漫画别名").flatMap { it.split('，') }.map { it.trim() }.filter { it.isNotEmpty() },
            thumbnailUrl = selectFirst(".hcover img")?.attr("src")?.toCoverUrl(),
            author = links("漫画作者").joinToString().ifEmpty { null },
            status = when (selectFirst(".status strong + span")?.text()) {
                "连载中" -> SManga.Status.ONGOING
                "已完结" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (region) {
                "日本漫画" -> "ja"
                "韩国漫画" -> "ko"
                "国产漫画", "港台漫画" -> "zh"
                else -> null
            },
            description = MarkdownDescription.Builder().description(intro()).build(),
            genres = listOfNotNull(region) + links("漫画剧情"),
            extraInfo = listOf(SManga.ExtraInfo("出品年代", links("出品年代"))),
        )
    }

    private fun Document.links(label: String) = select(".detail-list span:has(> strong:contains($label)) a").eachText()

    // The site cuts the text in two, and up to three characters are in both parts
    private fun Document.intro(): String? = select("#intro-all p").map { it.text().trimEnd('…') }
        .reduceOrNull { start, end -> start + end.drop((3 downTo 0).first { end.startsWith(start.takeLast(it)) }) }

    // Each list holds 90 chapters, newest first, but the lists go from the oldest to the newest.
    // The site only dates the series' last update, so only the newest chapter gets it
    private fun Document.toSChapters(mangaId: String): List<SChapter> {
        val newest = selectFirst(".detail-list .status a")?.attr("href")
        val updated = DATE_FORMAT.tryParseDate(select(".status .red").last()?.text(), ZONE)
        return select(".chapter-list ul").reversed().flatMap { it.select("a") }.map { link ->
            SChapter(
                url = link.absUrl("href").toHttpUrl().pathSegments.last().removeSuffix(".html"),
                name = link.attr("title"),
                dateUpload = if (link.attr("href") == newest) updated else 0L,
                memo = buildJsonObject { put("manga", mangaId) },
            )
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/${chapter.memo.getString("manga")}/${chapter.url}.html"

    // Pictures are full addresses, or paths on the site's own image host. A chapter without any has an empty one
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val script = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().selectFirst("script:containsData(eval)")!!.data()
        val files = Unpacker.unpack(script).substringAfter("\"fs\":").substringBefore(",\"fc\"").parseAs<List<String>>()
        return files.filter { it.isNotEmpty() }.mapIndexed { index, file ->
            Page(index, imageUrl = if (file.startsWith("/")) "$IMAGE_HOST$file" else file.toHttps())
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/list/", Fetch.DOCUMENT).asJsoup()
        .select(".filter-nav .filter")
        .map { filter ->
            filter.selectFirst("label")!!.text().removePrefix("按").removeSuffix("：") to filter.select("a").drop(1).map {
                it.text() to it.absUrl("href").toHttpUrl().pathSegments.last().substringBefore("-order")
            }
        }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs())

    companion object {
        private const val IMAGE_HOST = "https://images.tingliu.cc"
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
        private val ZONE = ZoneId.of("Asia/Shanghai")
    }
}
