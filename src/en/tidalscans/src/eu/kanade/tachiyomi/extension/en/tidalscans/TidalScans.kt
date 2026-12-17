package eu.kanade.tachiyomi.extension.en.tidalscans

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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

// SManga.url is the series slug; SChapter.url is "<slug>/<chapter number>".
@Source
abstract class TidalScans : KeiSource() {

    override val linksHeading = "Official"

    private val apiUrl get() = "$baseUrl/api/v1"

    // The whole catalogue is one small file, so there's a single page.
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val series = getSeriesList().sortedByDescending { it.updated }
        return MangasPage(series.map { it.toSManga() }, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val latest = client.get("$apiUrl/latest.json", Fetch.XHR).parseAs<LatestDto>()
        return MangasPage(latest.toSMangaList(), false)
    }

    // The site has no search endpoint; filter the catalogue on the device.
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val series = getSeriesList().filter { it.matches(query.trim()) }
        return MangasPage(series.map { it.toSManga() }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getSeries(slug).toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url)
        return SMangaUpdate(series.toSManga(), series.toSChapterList())
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}/"

    // The site writes chapter 12.5 as chapter-12-5
    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, number) = chapter.url.split('/')
        return "$baseUrl/series/$slug/chapter-${number.replace('.', '-')}/"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, number) = chapter.url.split('/')
        return client.get("$apiUrl/series/$slug/chapters/$number.json", Fetch.XHR).parseAs<PagesDto>().toPageList()
    }

    private suspend fun getSeriesList() = client.get("$apiUrl/series.json", Fetch.XHR).parseAs<SeriesListDto>().series

    private suspend fun getSeries(slug: String) = client.get("$apiUrl/series/$slug.json", Fetch.XHR).parseAs<SeriesDetailsDto>()
}
