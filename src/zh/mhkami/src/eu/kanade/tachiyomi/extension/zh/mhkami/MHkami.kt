package eu.kanade.tachiyomi.extension.zh.mhkami

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.setMobileUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

@Source
abstract class MHkami : KeiSource() {

    private val siteZone = ZoneId.of("Asia/Shanghai")
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(siteZone)

    // Yemancomic redirects desktop browsers to another site
    override fun Headers.Builder.configureHeaders() = setMobileUserAgent()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::refreshExpiredImage)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", getFilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        suspend fun fetch(day: Int) = client.get("$baseUrl/update/$day.html", Fetch.DOCUMENT)
            .asJsoup()
            .select(".update-body li.comic-item")

        val today = LocalDate.now(siteZone)

        val mangas = coroutineScope {
            (0L..2L).map { daysAgo ->
                async { fetch(today.minusDays(daysAgo).dayOfWeek.value) }
            }.awaitAll().flatten()
        }.map {
            SManga(
                url = it.selectFirst("a")!!.attr("href").removePrefix("/book/").trim('/'),
                title = it.selectFirst("p.title")!!.text().cleanTitle(),
                thumbnailUrl = it.selectFirst("img")?.absUrl("src"),
            )
        }

        return MangasPage(mangas, false)
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/book/${manga.url}"

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val dto = if (query.isEmpty()) {
            val body = FormBody.Builder().apply {
                filters.forEach {
                    when (it) {
                        is AreaFilter -> add("area", it.selected)
                        is TagFilter -> add("tags", it.selected)
                        is StatusFilter -> add("full", it.selected)
                        else -> {}
                    }
                }
                add("page", page.toString())
            }.build()
            client.post("$baseUrl/api/comic/index/lists", Fetch.XHR, body)
        } else {
            val body = FormBody.Builder().add("key", query).build()
            client.post("$baseUrl/api/front/index/search", Fetch.XHR, body)
        }.parseAs<MangaList>()

        return MangasPage(dto.data.map { it.toSManga() }, page < dto.end)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // Both sources get the link, and the same id is another series on each
        if (("yemancomic" in url.host) != ("yemancomic" in baseUrl)) return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        return getMangaUpdate(SManga(url = id.toString(), title = ""), emptyList(), true, false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val mangaTitle = document.selectFirst("#js_comic-title")!!.text().cleanTitle()
        val tags = document.select(".types a.type").map { it.text() }
        val details = SManga(
            url = manga.url,
            title = mangaTitle,
            altTitles = document.title().substringAfter("又名", "").substringBefore(" 最新章节")
                .split(',', '、')
                .map { it.trim().cleanTitle() }
                .filter { it.isNotEmpty() && it != mangaTitle },
            thumbnailUrl = document.selectFirst(".book-cover img")?.absUrl("src"),
            author = document.selectFirst("span.author")?.text()?.cleanAuthor(),
            status = when (document.selectFirst("span.origin")?.text()) {
                "连载" -> SManga.Status.ONGOING
                "完结" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            description = document.selectFirst("#js_desc_content")?.text()?.cleanDescription(),
            genres = tags,
            readingMode = tags.readingMode(),
        )

        val chapterList = document.select("a.comic-chapter-link").map {
            SChapter(url = it.attr("href"), name = it.text())
        }.reversed()
        chapterList.firstOrNull()?.dateUpload = dateFormat.tryParseDateTime(document.selectFirst(".update_time")?.text())

        return SMangaUpdate(details, chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        return List(openReader(chapterUrl).pageCount) { Page(it, url = "$chapterUrl#$it") }
    }

    override suspend fun getImageUrl(page: Page): String = readerLock.withLock {
        val pageUrl = page.url.toHttpUrl()
        val chapterUrl = page.url.substringBefore('#')
        val index = pageUrl.fragment!!.toInt()

        readers.values.removeAll { it.isStale }
        val reader = readers[chapterUrl] ?: openReader(chapterUrl)

        if (index !in reader.images) {
            val offset = index - index % 10
            val body = FormBody.Builder()
                .add("id", pageUrl.pathSegments[2].removeSuffix(".html"))
                .add("aid", pageUrl.pathSegments[1])
                .add("offset", offset.toString())
                .add("limit", "10")
                .add("ctok", reader.token)
                .build()
            client.post(pageUrl.resolve("/api/comic/read/pics")!!, Fetch.XHR.from(chapterUrl), body)
                .parseAs<ImageList>()
                .urls
                .forEachIndexed { i, url -> reader.images[offset + i] = url }
        }

        reader.images.getValue(index).toHttpUrl().newBuilder().fragment(page.url).build().toString()
    }

    private class Reader(val token: String, val pageCount: Int) {
        val images = mutableMapOf<Int, String>()

        // Image addresses expire after ten minutes
        private val openedAt = Clock.System.now()
        val isStale get() = Clock.System.now() - openedAt > 5.minutes
    }

    private val readers = ConcurrentHashMap<String, Reader>()
    private val readerLock = Mutex()

    private suspend fun openReader(chapterUrl: String): Reader {
        val slots = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().select(".reader-pic-slot")
        return Reader(slots.attr("data-ctok"), slots.size).also { readers[chapterUrl] = it }
    }

    // The app stores the image addresses of the chapters it has opened
    private fun refreshExpiredImage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val pageUrl = request.url.fragment
        if (response.code != 401 || pageUrl == null) return response

        response.close()
        val imageUrl = runBlocking { getImageUrl(Page(0, url = pageUrl)) }
        return chain.proceed(request.newBuilder().url(imageUrl).build())
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        TagFilter(),
        AreaFilter(),
        StatusFilter(),
    )
}
