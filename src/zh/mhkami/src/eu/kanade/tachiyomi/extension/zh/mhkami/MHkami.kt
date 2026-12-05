package eu.kanade.tachiyomi.extension.zh.mhkami

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Source
abstract class MHkami : KeiSource() {

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(page, "", getFilterList())

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        suspend fun fetch(day: Int) = client.get("$baseUrl/update/$day.html", Fetch.DOCUMENT)
            .asJsoup()
            .select(".update-body li.comic-item")

        val today = LocalDate.now().dayOfWeek.value

        val mangas = coroutineScope {
            (today downTo today - 2).map { day ->
                async { fetch(day) }
            }.awaitAll().flatten()
        }.map {
            SManga.create().apply {
                url = it.selectFirst("a")!!.attr("href").removePrefix("/book/").trim('/')
                title = it.selectFirst("p.title")!!.text()
                thumbnail_url = it.selectFirst("img")?.absUrl("src")
            }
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
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        return fetchMangaUpdate(
            SManga.create().apply { this.url = id.toString() },
            emptyList(),
            true,
            false,
        ).manga()
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val details = SManga.create().apply {
            url = manga.url
            title = document.selectFirst("#js_comic-title")!!.text()
            author = document.selectFirst("span.author")?.text()?.replace("\\,", ", ")
            description = document.selectFirst("#js_desc_content")?.text()
            genre = document.select(".types a.type").joinToString { it.text() }
            status = when (document.selectFirst("span.origin")?.text()) {
                "连载" -> SManga.ONGOING
                "完结" -> SManga.COMPLETED
                else -> SManga.UNKNOWN
            }
            thumbnail_url = document.selectFirst(".book-cover img")?.absUrl("src")
        }

        val chapterList = document.select("a.comic-chapter-link").map {
            SChapter.create().apply {
                setUrlWithoutDomain(it.attr("href"))
                name = it.text()
            }
        }.apply {
            val lastUpdated = document.selectFirst(".update_time")?.text().orEmpty()
            lastOrNull()?.date_upload = dateFormat.tryParseDateTime(lastUpdated)
        }.reversed()

        return SMangaUpdate(details, chapterList)
    }

    // Windows/missing UA returns static urls, unlike dynamic "reader-mode-prevent" if mobile/Linux.
    private val pagesHeaders get() = headersBuilder()
        .set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
        .build()

    override suspend fun getPageList(chapter: SChapter) = client.get("$baseUrl${chapter.url}", pagesHeaders, Fetch.DOCUMENT).asJsoup()
        .select("#img-box img")
        .mapIndexed { i, img -> Page(i, imageUrl = img.absUrl("src")) }

    override fun getFilterList(data: JsonElement?) = FilterList(
        TagFilter(),
        AreaFilter(),
        StatusFilter(),

    )
}
