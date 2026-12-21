package eu.kanade.tachiyomi.extension.en.tsukicomics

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
import keiyoushi.utils.getBooleanOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class TsukiComics : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ImageInterceptor(::fetchPages))

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchCatalogue().sortedByDescending { it.monthlyViews }.toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchCatalogue().sortedByDescending { it.lastUpdate }.toMangasPage()

    // The site has no search API: its search box filters the catalogue in the page
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = fetchCatalogue().filter { it.matches(query.trim()) }.toMangasPage()

    private suspend fun fetchCatalogue(): List<SeriesDto> = client.get("$baseUrl/api/series", Fetch.XHR).parseAs<SeriesListDto>().series

    private fun List<SeriesDto>.toMangasPage() = MangasPage(map { it.toSManga() }, hasNextPage = false)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host || url.pathSegments[0] != "series") return null
        val id = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = client.get("$baseUrl/api/series/${manga.url}", Fetch.XHR).parseAs<SeriesDetailsDto>().series
        return SMangaUpdate(series.toSManga()) {
            if (fetchChapters) series.toChapters(isSubscriber()) else chapters
        }
    }

    // Guests get a 401. Subscribers sign in through WebView.
    private suspend fun isSubscriber(): Boolean {
        val response = client.get("$baseUrl/api/subscription", Fetch.XHR, ensureSuccess = false)
        if (response.code == 401) {
            response.close()
            return false
        }
        return response.parseAs<SubscriptionDto>().isActive
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/series/${chapter.memo.getString(MEMO_SERIES)}/chapters/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBooleanOrNull(MEMO_LOCKED) == true) return emptyList()
        return fetchPages(chapter.memo.getString(MEMO_SERIES), chapter.url)
    }

    private suspend fun fetchPages(seriesId: String, chapterId: String): List<Page> = client.get("$baseUrl/api/series/$seriesId/chapters/$chapterId", Fetch.XHR)
        .parseAs<ReaderDto>()
        .toPages(seriesId, chapterId)

    companion object {
        const val MEMO_SERIES = "series"
        const val MEMO_LOCKED = "locked"
    }
}
