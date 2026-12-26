package eu.kanade.tachiyomi.extension.all.karhscans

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class KarhScans : KeiSource() {

    override fun getHomeUrl() = "$baseUrl/$lang"

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = apiUrl("chapters").addPage(page).build()

        // The feed mixes both languages, with no parameter to pick one
        val mangas = client.get(url, Fetch.XHR).parseAs<ListDto<LatestChapterDto>>().data
            .filter { it.mangaContentLocale == lang }
            .distinctBy { it.mangaId }
            .map { it.toSManga(baseUrl) }
        return MangasPage(mangas, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = apiUrl("manga")
            .addQueryParameter("contentLocale", lang)
            .addQueryParameter("search", query)
            .addPage(page)
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<ListDto<MangaDto>>()
        return MangasPage(result.data.map { it.toSManga(baseUrl, lang) }, result.pagination.hasNext)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.host != baseUrl.toHttpUrl().host || segments.size < 2 || segments[0] != lang) return null

        val mangaUrl = siteUrl(segments[1]).build()
        val id = client.get(mangaUrl, Fetch.DOCUMENT).asJsoup()
            .selectFirst("#mangaChaptersSection")?.attr("data-manga-id")
            ?: return null
        return getMangaDetails(id).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = siteUrl(manga.memo.getString("slug")).build().toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    private suspend fun getMangaDetails(id: String): SManga {
        val url = apiUrl("manga").addPathSegment(id).build()
        return client.get(url, Fetch.XHR).parseAs<DataDto<MangaDto>>().data.toSManga(baseUrl, lang)
    }

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val slug = manga.memo.getString("slug")
        return buildList {
            var page = 1
            do {
                val url = apiUrl("manga")
                    .addPathSegment(manga.url)
                    .addPathSegment("chapters")
                    .addQueryParameter("sort", "newest")
                    .addPage(page++)
                    .build()
                val result = client.get(url, Fetch.XHR).parseAs<ListDto<ChapterDto>>()
                result.data.mapTo(this) { it.toSChapter(slug, lang) }
            } while (result.pagination.hasNext)
        }
    }

    override fun getChapterUrl(chapter: SChapter) = siteUrl(chapter.memo.getString("slug"))
        .addPathSegment(chapter.memo.getString("number"))
        .build()
        .toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = apiUrl("chapters").addPathSegment(chapter.url).addPathSegment("pages").build()
        return client.get(url, Fetch.XHR).parseAs<DataDto<List<PageDto>>>().data
            .mapIndexed { index, page -> Page(index, imageUrl = baseUrl + page.imageUrl) }
    }

    private fun siteUrl(slug: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(lang)
        .addPathSegment(slug)

    private fun apiUrl(path: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("api")
        .addPathSegment(path)

    private fun HttpUrl.Builder.addPage(page: Int) = addQueryParameter("page", page.toString())
        .addQueryParameter("limit", "100")
}
