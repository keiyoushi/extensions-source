package eu.kanade.tachiyomi.extension.ja.mangarw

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MangaRw : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(permits = 3, period = 1.seconds)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/?page=$page", Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document, page)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/browse?page=$page", Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document, page)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            if (query.isNotBlank()) addQueryParameter("q", query)
            filters.filterIsInstance<QueryFilter>().forEach { it.applyTo(this) }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document, page)
    }

    private fun parseMangaList(document: Document, page: Int): MangasPage {
        val mangas = document.select("a[href^=/manga/]").mapNotNull { element ->
            val href = element.attr("href")
            if (!mangaUrlRegex.matches(href)) return@mapNotNull null
            val title = element.attr("title").ifEmpty { element.text() }
            if (title.isEmpty()) return@mapNotNull null
            SManga(
                url = href,
                title = title,
                thumbnailUrl = element.selectFirst("img")?.let { it.attrOrNull("abs:data-src") ?: it.attrOrNull("abs:src") },
            )
        }.distinctBy { it.url }

        val hasNextPage = document.selectFirst("a[href*=page=${page + 1}]") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val document = client.get(baseUrl + manga.url, Fetch.DOCUMENT).asJsoup()
                manga.apply {
                    title = document.selectFirst("h1")!!.text()
                    thumbnailUrl = document.selectFirst("img[src*=covers]")?.attrOrNull("abs:src") ?: thumbnailUrl
                    description = MarkdownDescription.Builder()
                        .description(document.selectFirst("div.description, p.synopsis"))
                        .build()
                    genre = document.select("a[href*=genre]").joinToString { it.text() }.ifEmpty { null }
                }
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                val mangaId = manga.url.substringAfterLast('/')
                val document = client.get("$baseUrl/api/v1/chapters?id=$mangaId", Fetch.XHR).asJsoup()
                document.select("option[value]").map { option ->
                    val chapterName = option.text()
                    SChapter.create().apply {
                        url = "/read?id=${option.attr("value")}"
                        name = chapterName
                        chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toFloatOrNull()?.let { chapterNumber = it }
                    }
                }
            } else {
                chapters
            }
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(baseUrl + chapter.url, Fetch.DOCUMENT).asJsoup()
        return document.select("img[src*=mangabuzz], img[data-src*=mangabuzz]")
            .mapNotNull { it.attrOrNull("abs:data-src") ?: it.attrOrNull("abs:src") }
            .distinct()
            .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        AdultFilter(),
    )

    private val mangaUrlRegex = Regex("/manga/[^/]+/\\d+")
    private val chapterNumberRegex = Regex("第(\\d+(?:\\.\\d+)?)話")
}
