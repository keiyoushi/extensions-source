package eu.kanade.tachiyomi.multisrc.uzaymanga

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

abstract class UzayManga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3) { it.host == baseUrl.toHttpUrl().host }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page) {
        addQueryParameter("sort", "popular")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        return getData(url).parseAs<HomePage>().lastEpisodes.toMangasPage(baseUrl)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("search", query)
        filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        return getData(url).parseAs<BrowsePage>().toMangasPage(baseUrl)
    }

    private suspend fun getData(page: HttpUrl): JsonElement {
        val url = page.newBuilder()
            .addPathSegment("__data.json")
            // Leaves out the data of the two layouts around the page
            .addQueryParameter("x-sveltekit-invalidated", "001")
            .build()
        return client.get(url, Fetch.XHR).parseAs<SvelteData>().toJson()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = "/manga/$slug", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val data = getData(getMangaUrl(manga).toHttpUrl())
        return SMangaUpdate(
            data.parseAs<SeriesPage>().series.toSManga(baseUrl),
            data.parseAs<EpisodeListPage>().series.toSChapterList(),
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getData(getMangaUrl(manga).toHttpUrl())
        .parseAs<SeriesPage>().recommended.map { it.toSManga(baseUrl) }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val images = getData(getChapterUrl(chapter).toHttpUrl()).parseAs<EpisodePage>().episode.images
        // The images move to another host from time to time
        val cdnUrl = client.get("$baseUrl/_app/env.js", Fetch.SCRIPT)
            .parseAs<Settings> { it.substringAfter("env=") }.cdnUrl.toHttpUrl()
        return images.mapIndexed { index, image -> Page(index, imageUrl = cdnUrl.resolve(image)!!.toString()) }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        CategoryFilter(),
        StatusFilter(),
        CountryFilter(),
    )
}
