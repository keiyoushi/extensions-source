package eu.kanade.tachiyomi.extension.tr.okuscans

import eu.kanade.tachiyomi.multisrc.duckscans.DuckScans
import eu.kanade.tachiyomi.multisrc.duckscans.ReaderInterceptor
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.model.MangasPage
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class OkuScans : DuckScans() {

    override val supportsFilterFetching = false

    // The API takes 180 requests a minute, and the images are refused for a while when asked too fast
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(ReaderInterceptor())
        .rateLimit(5, 2.seconds) { it.encodedPath.startsWith("/api/") }
        .rateLimit(4) { it.encodedPath.startsWith("/uploads/seri/") }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSeriesList(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSeriesList(page) {
        addQueryParameter("sort", "updated")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getSeriesList(page) {
        if (query.isNotBlank()) addQueryParameter("search", query.trim())
        filters.filterIsInstance<ParameterFilter>().forEach { it.addTo(this) }
    }

    // The catalogue is far too large to be loaded at once, unlike the theme's other sites
    private suspend fun getSeriesList(page: Int, parameters: HttpUrl.Builder.() -> Unit = {}): MangasPage {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "50")
            .apply(parameters)
            .build()
        val list = client.get(url, Fetch.XHR.from("$baseUrl/series")).parseAs<SeriesPageDto>()
        return MangasPage(list.data.map { it.toSManga(url) }, list.hasNextPage)
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        GenreFilter(),
    )
}
