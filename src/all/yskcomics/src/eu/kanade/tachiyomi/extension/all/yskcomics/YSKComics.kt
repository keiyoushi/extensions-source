package eu.kanade.tachiyomi.extension.all.yskcomics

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
import keiyoushi.utils.parseAs
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class YSKComics : KeiSource() {
    private val apiBaseUrl get() = "https://api.${baseUrl.toHttpUrl().host.removePrefix("www.")}"

    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("x-localization", lang)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val data = client.get("$baseUrl/api/home/best-comics", Fetch.XHR).parseAs<PopularDto>().data
        return MangasPage(
            mangas = data.map { it.toSManga(lang) },
            hasNextPage = false,
        )
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val data = client.get("$baseUrl/api/home/latest-comics?page=$page", Fetch.XHR).parseAs<ComicListDto>().data
        return MangasPage(
            mangas = data.dataMessages.map { it.toSManga(lang) },
            hasNextPage = data.meta.linkNext != null,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val host = baseUrl.toHttpUrl().host
        val segments = url.pathSegments
        if (url.host != host && "www.${url.host}" != host) return null
        if (segments.size < 3 || segments[0] != lang || segments[1] != "comic") return null
        return fetchMangaDetails(segments[2]).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val title = query.trim()
        val url = "$apiBaseUrl/api/v1/filter/comics".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply { if (title.isNotEmpty()) addQueryParameter("comic_name", title) }
            .build()

        val data = client.get(url, Fetch.XHR).parseAs<ComicListDto>().data
        if (page == 1 && data.dataMessages.isEmpty() && title.length >= 3) return quickSearch(title)
        return MangasPage(
            // A search by title returns the comics of every language
            mangas = data.dataMessages.filter { it.isIn(lang) }.map { it.toSManga(lang) },
            hasNextPage = data.meta.linkNext != null,
        )
    }

    // The search box in the header of the site: ten comics at most, but it forgives typos and missing hyphens
    private suspend fun quickSearch(title: String): MangasPage {
        val url = "$apiBaseUrl/api/v1/search-comics-home".toHttpUrl().newBuilder()
            .addQueryParameter("name", title)
            .build()

        val data = client.get(url, Fetch.XHR).parseAs<QuickSearchDto>().data
        return MangasPage(
            mangas = data.map { it.toSManga(lang) },
            hasNextPage = false,
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga.url.substringAfterLast('/')) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga.url.substringAfterLast('/')) else chapters },
    )

    private suspend fun fetchMangaDetails(slug: String): SManga = client.get("$baseUrl/api/comic/$slug", Fetch.XHR)
        .parseAs<DetailsDto>().data.toSManga(lang)

    private suspend fun fetchChapterList(slug: String): List<SChapter> = buildList {
        var page = 1
        do {
            val data = client.get("$baseUrl/api/comic/chapter/$slug?page=$page", Fetch.XHR).parseAs<ChapterDto>().data
            data.dataMessages.mapTo(this) { it.toSChapter(lang) }
            page++
        } while (data.meta.linkNext != null)
    }.asReversed()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val slug = chapter.url.substringAfterLast('/')
        val data = client.get("$baseUrl/api/chapters/images/$slug", Fetch.XHR).parseAs<PageDto>().data
        return data.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }
}
