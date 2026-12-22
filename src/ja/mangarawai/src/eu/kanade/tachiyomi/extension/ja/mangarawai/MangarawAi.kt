package eu.kanade.tachiyomi.extension.ja.mangarawai

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getInt
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangarawAi : KeiSource() {

    override val supportsRelatedMangas get() = true

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ImageInterceptor(::fetchPages))

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList("$baseUrl/ranking/$page/")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("$baseUrl/page/$page/")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isBlank()) {
            "$baseUrl/${filters.firstInstance<CategoryFilter>().path}/$page/"
        } else {
            baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("s", query.trim())
                .addQueryParameter("page", page.toString())
                .build()
                .toString()
        }
        return getMangaList(url)
    }

    private suspend fun getMangaList(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseMangaCards(document), document.selectFirst(".pagination .next:not(.disabled)") != null)
    }

    private fun parseMangaCards(document: Document): List<SManga> = document.select(".pa-list-item").map { element ->
        SManga(
            url = element.selectFirst("a")!!.absUrl("href").toHttpUrl().pathSegments[1],
            title = element.selectFirst("h3")!!.text().removeSuffix(TITLE_SUFFIX),
            thumbnailUrl = element.selectFirst("img")?.attrOrNull("abs:data-src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = buildUrl(manga.url)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document, manga.url))
    }

    private fun parseDetails(document: Document, slug: String) = SManga(
        url = slug,
        title = document.selectFirst("h1.padding-title")!!.text().removeSuffix(TITLE_SUFFIX),
        thumbnailUrl = document.selectFirst("img.post-cover")?.attrOrNull("abs:src"),
        description = MarkdownDescription.Builder()
            // Opens with an SEO line, "<romanized title> Raw"
            .description(document.selectFirst(".post-des")?.apply { selectFirst("strong")?.remove() })
            .altTitles(listOfNotNull(document.selectFirst(".post-table tr:contains(代替名) > td:last-child")?.textOrNull()))
            .build(),
        genres = document.select(".post-table a.category").eachText().distinct(),
    )

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = parseMangaCards(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())

    override fun getChapterUrl(chapter: SChapter): String = buildUrl(chapter.memo.getString(MEMO_MANGA_SLUG), chapter.url)

    private fun parseChapters(document: Document, slug: String): List<SChapter> {
        val chapterMemo = buildJsonObject {
            put(MEMO_MANGA_ID, document.selectFirst(".btn-bookmark-add")!!.attr("data-id").toInt())
            put(MEMO_MANGA_SLUG, slug)
        }
        return document.select(".basic-list li").map { element ->
            val link = element.selectFirst("a.ch-name")!!
            SChapter(
                url = link.absUrl("href").toHttpUrl().pathSegments[2],
                name = link.text(),
                // The newest chapter has a "new" icon instead of a date for its first days
                dateUpload = DATE_FORMAT.tryParseDate(element.selectFirst("span")?.text(), ZoneOffset.UTC),
                memo = chapterMemo,
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchPages(
        chapter.memo.getInt(MEMO_MANGA_ID),
        chapter.url.removeSurrounding("第", "話").toDouble(),
    )

    private suspend fun fetchPages(mangaId: Int, chapterNumber: Double): List<Page> {
        val body = PageListRequest(mangaId, chapterNumber).toJsonRequestBody()
        return client.post("$baseUrl/api/v1/get/c", Fetch.XHR, body)
            .parseAs<PageListDto>()
            .toPages(baseUrl.toHttpUrl().host, mangaId, chapterNumber)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("カテゴリーはキーワード検索では無視されます"),
        CategoryFilter(),
    )

    private fun buildUrl(vararg segments: String): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("manga")
        .apply { segments.forEach { addPathSegment(it) } }
        .addPathSegment("")
        .build()
        .toString()

    companion object {
        private const val TITLE_SUFFIX = " Raw Free"
        private const val MEMO_MANGA_ID = "manga_id"
        private const val MEMO_MANGA_SLUG = "manga_slug"

        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy年MM月dd日", Locale.ROOT)
    }
}
