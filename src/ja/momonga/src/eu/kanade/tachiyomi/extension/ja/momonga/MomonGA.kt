package eu.kanade.tachiyomi.extension.ja.momonga

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MomonGA : KeiSource() {
    override val supportsLatest = false

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy年M月d日H時", Locale.ROOT)

    override suspend fun getPopularManga(page: Int): MangasPage = parseMangaList(client.get("$baseUrl/popularity/", Fetch.DOCUMENT))

    override suspend fun getLatestUpdates(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) {
                if (page > 1) addPathSegments("page/$page/")
                addQueryParameter("s", query)
            } else {
                val path = filters.firstInstance<CategoryFilter>().toUriPart()
                addPathSegments(if (page > 1) "$path/page/$page/" else "$path/")
            }
        }.build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || !POST_PATH.matches(url.encodedPath)) return null

        val manga = SManga.create().apply { this.url = url.encodedPath }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga
            .apply { initialized = true }
    }

    private fun parseMangaList(response: Response): MangasPage {
        val document = response.asJsoup()

        // The ranking pages repeat their list
        val mangas = document.selectFirst("div.post-list")!!.select("> a").map { element ->
            SManga.create().apply {
                setUrlWithoutDomain(element.absUrl("href"))
                title = element.selectFirst("span")!!.text()
                thumbnail_url = element.selectFirst("div.post-list-image > img")?.absUrl("src")
            }
        }

        return MangasPage(mangas, document.selectFirst("div.wp-pagenavi > a.nextpostslink") != null)
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val response = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        val chapterUrl = response.request.url.encodedPath
        val document = response.asJsoup()

        val details = SManga.create().apply {
            url = chapterUrl
            val descriptionBuilder = MarkdownDescription.Builder()
                .info(document.selectFirst("#post-number")?.text())
            document.select("#post-tag > div.post-tag-table").forEach { div ->
                val tags = div.select("div.post-tags > a").map { it.text() }
                when (val label = div.selectFirst("div.post-tag-title")!!.text()) {
                    "サークル" -> artist = tags.joinToString()
                    "作者" -> author = tags.joinToString()
                    "内容" -> genre = tags.joinToString()
                    else -> descriptionBuilder.field(label, tags)
                }
            }
            description = descriptionBuilder.build()
            title = document.selectFirst("#post-data > h1")!!.text()
            thumbnail_url = document.selectFirst("#post-hentai img")?.absUrl("src")
            status = SManga.COMPLETED
            update_strategy = UpdateStrategy.ONLY_FETCH_ONCE
        }

        val chapter = SChapter.create().apply {
            name = "単一章"
            chapter_number = 1f
            url = chapterUrl
            date_upload = dateFormat.tryParseDateTime(document.selectFirst("#post-time")?.text(), ZONE)
        }

        return SMangaUpdate(details, listOf(chapter))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        return document.select("#post-hentai img").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        CategoryFilter(),
    )

    companion object {
        private val POST_PATH = Regex("""/[a-z]+/mo\d+/?""")
        private val ZONE = ZoneId.of("Asia/Tokyo")
    }
}
