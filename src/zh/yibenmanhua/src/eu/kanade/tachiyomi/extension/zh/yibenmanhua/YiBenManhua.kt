package eu.kanade.tachiyomi.extension.zh.yibenmanhua

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.setDesktopUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getBooleanOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock

@Source
abstract class YiBenManhua : KeiSource() {

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT).withZone(ZoneId.of("Asia/Shanghai"))

    // Phones are redirected to another site
    override fun Headers.Builder.configureHeaders() = setDesktopUserAgent()

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaList(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaList(page, order = "3")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isEmpty()) {
            return fetchMangaList(
                page,
                category = filters.firstInstance<CategoryFilter>().selected,
                status = filters.firstInstance<StatusFilter>().selected,
                payment = filters.firstInstance<PaymentFilter>().selected,
                order = filters.firstInstance<SortFilter>().selected,
            )
        }

        val url = "$baseUrl/api/cartoon/searchResult".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pagesize", "20")
            .build()
        return client.get(url, Fetch.XHR).parseAs<ApiResponse<MangaList>>().data.toMangasPage(page)
    }

    private suspend fun fetchMangaList(
        page: Int,
        category: String = "0",
        status: String = "0",
        payment: String = "0",
        order: String = "0",
    ): MangasPage {
        val body = FormBody.Builder()
            .add("page", page.toString())
            .add("pagesize", "20")
            .add("cartoon_category_id", category)
            .add("is_pay", payment)
            .add("is_end", status)
            .add("order", order)
            .build()
        return client.post("$baseUrl/api/cartoon/list", Fetch.XHR, body).parseAs<ApiResponse<MangaList>>().data.toMangasPage(page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        // /comic/id/<id> or /chapter/comic/<id>/chapter/<chapter id>
        val id = url.pathSegments.getOrNull(2)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comic/id/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        // The site's own links have a code instead of the id, "YBMjcy" for 34
        val id = document.selectFirst(".see a")!!.absUrl("href").toHttpUrl().pathSegments[2]
        val volumes = document.select(".roll")

        val details = SManga(
            url = id,
            title = document.selectFirst(".title i")!!.text(),
            thumbnailUrl = document.selectFirst("img.cover")?.absUrl("src"),
            author = document.selectFirst(".writer")?.text()?.removePrefix("作者：")?.removeEditor(),
            description = MarkdownDescription.Builder().description(document.selectFirst(".matter")).build(),
            genres = document.select(".tag span").map { it.text().trim('/', ' ') },
            status = if (volumes.select(".title b").all { "完结" in it.text() }) SManga.Status.COMPLETED else SManga.Status.ONGOING,
            rating = SManga.Rating.of(document.selectFirst(".finer")?.text()?.filter(Char::isDigit)?.toIntOrNull(), 100),
            banner = document.selectFirst("#real_Img")?.absUrl("src"),
        )

        return SMangaUpdate(details, volumes.flatMap { it.parseVolume(id) })
    }

    // Newest volume first, but oldest chapter first in each
    private fun Element.parseVolume(mangaId: String): List<SChapter> {
        val volume = VOLUME_REGEX.find(selectFirst(".title p")!!.text())?.let { NUMERALS.indexOf(it.groupValues[1]) + 1 }

        return select("li a").map { link ->
            val locked = link.selectFirst("img.lk") != null
            SChapter(
                url = link.absUrl("href").toHttpUrl().pathSegments.last(),
                name = link.selectFirst(".name b")!!.text(),
                volume = volume,
                dateUpload = dateFormat.tryParseDate(link.selectFirst(".num")?.text()),
                contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
                note = link.selectFirst(".name i")?.text(),
                memo = buildJsonObject {
                    put("manga", mangaId)
                    if (locked) put("locked", true)
                },
            )
        }.asReversed()
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/chapter/comic/${chapter.memo.getString("manga")}/chapter/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBooleanOrNull("locked") == true) return emptyList()

        val mangaId = chapter.memo.getString("manga")
        val timestamp = Clock.System.now().epochSeconds
        val sign = "cartoon_id${mangaId}chapter_id${chapter.url}modesupppertimestamp$timestamp".md5().toHexString().uppercase()
        val url = "$baseUrl/api/chapter/index".toHttpUrl().newBuilder()
            .addQueryParameter("cartoon_id", mangaId)
            .addQueryParameter("chapter_id", chapter.url)
            .addQueryParameter("mode", "suppper")
            .addQueryParameter("timestamp", timestamp.toString())
            .addQueryParameter("sign", sign)
            .build()
        return client.get(url, Fetch.XHR.from(getChapterUrl(chapter))).parseAs<ApiResponse<ImageList>>().data.toPages()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("搜索时筛选无效"),
        SortFilter(),
        CategoryFilter(),
        StatusFilter(),
        PaymentFilter(),
    )

    companion object {
        private const val NUMERALS = "一二三四五六七八九十"
        private val VOLUME_REGEX = Regex("^第([$NUMERALS])卷")
    }
}
