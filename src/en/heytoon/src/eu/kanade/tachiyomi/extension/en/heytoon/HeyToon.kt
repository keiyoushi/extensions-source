package eu.kanade.tachiyomi.extension.en.heytoon

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class HeyToon : KeiSource() {
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page != 1) {
            return getSearchMangaList(page - 1, "", SortFilter.popular)
        }

        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()

        val entries = document.select("section[class*=slider]:has(h2:matches((?i)popular|trending)) a").map { element ->
            SManga(
                url = element.absUrl("href").toHttpUrl().encodedPath,
                title = element.text(),
                thumbnailUrl = element.selectFirst("img[alt!=badge]")?.absUrl("data-src"),
            )
        }

        return MangasPage(entries, hasNextPage = true)
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.latest)

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Doesn't work with text search"),
        Filter.Separator(),
        SortFilter(),
        GenreFilter(),
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) {
            return querySearch(query)
        }

        val url = "$baseUrl/en/genres".toHttpUrl().newBuilder().apply {
            filters.firstInstanceOrNull<GenreFilter>()?.selected?.also { genre ->
                addPathSegment(genre)
            }
            filters.firstInstance<SortFilter>().sort.also { sort ->
                addQueryParameter("orderBy", sort)
            }
            if (page > 1) {
                addQueryParameter("page", page.toString())
            }
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val entries = document.select("div[class*=comicItem] a").map { element ->
            val cover = element.selectFirst("img[alt!=badge]")!!
            SManga(
                url = element.absUrl("href").toHttpUrl().encodedPath,
                title = cover.attr("title"),
                thumbnailUrl = cover.absUrl("data-src"),
            )
        }

        val hasNextPage = document.selectFirst(".wp-pagenavi .nextpostslink") != null

        return MangasPage(entries, hasNextPage)
    }

    private suspend fun querySearch(query: String): MangasPage {
        val url = "$baseUrl/api/complete-search".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .build()

        val ajaxHeaders = headersBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .build()

        val data = client.get(url, ajaxHeaders, Fetch.XHR).parseAs<List<Comic>>()

        val entries = data.map { comic ->
            SManga(
                url = baseUrl.toHttpUrl().resolve(comic.url)!!.encodedPath,
                title = comic.title,
                thumbnailUrl = comic.cover,
            )
        }

        return MangasPage(entries, hasNextPage = false)
    }

    @Serializable
    class Comic(
        @SerialName("linkComic") val url: String,
        val title: String,
        @SerialName("raw_thumb") val cover: String?,
    )

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val badges = document.select(".badgeArea span").eachText()
        val details = SManga(
            url = manga.url,
            title = document.selectFirst("#titleSubWrapper h1.titCon")!!.text(),
            thumbnailUrl = document.selectFirst("meta[property=og:image]")?.absUrl("content"),
            status = when {
                "Up" in badges -> SManga.Status.ONGOING
                "Completed" in badges -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#modal_detail .cont_area p"))
                .build(),
            genres = document.select("#modal_detail a[href*=genres]").eachText(),
        )

        val chapterList = document.select(".episodeListConPC a#episodeItemCon").map {
            SChapter(
                url = it.absUrl("href").toHttpUrl().encodedPath,
                name = it.selectFirst(".comicInfo p.episodeStitle")!!.text().removeSuffix(" - read"),
                dateUpload = dateFormat.tryParseDate(it.selectFirst(".comicInfo .episodeDate")?.text()),
            )
        }.asReversed()

        return SMangaUpdate(details, chapterList)
    }

    private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        return document.select("#comicContent img").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }
}
