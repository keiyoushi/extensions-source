package eu.kanade.tachiyomi.extension.ko.manakor

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

@Source
abstract class Manakor : KeiSource() {
    // The number in the domain goes up with each move, and the old ones redirect to the current one
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = listOf(client.get(baseUrl, Fetch.DOCUMENT).use { it.request.url.toString() })

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.VIEWS)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val site = baseUrl.toHttpUrl()
        val url = site.newBuilder()
        if (query.isNotBlank()) {
            url.addPathSegment("search").addQueryParameter("q", query.trim()).addPage(page)
            return getProps<SearchProps>(url.build()).results.toMangasPage(site)
        }

        filters.firstInstanceOrNull<RankingFilter>()?.value?.let { period ->
            url.addPathSegment("ranking").addQueryParameter("period", period)
            return getProps<RankingProps>(url.build()).toMangasPage(site)
        }

        // An address with a default value, or with a status outside of the main list, redirects to the first page
        val type = filters.firstInstanceOrNull<TypeFilter>()?.value
        type?.let(url::addPathSegment)
        filters.filterIsInstance<QueryFilter>()
            .filterNot { it is StatusFilter && type != null }
            .forEach { filter -> filter.value?.let { url.addQueryParameter(filter.param, it) } }
        return getProps<ListProps>(url.addPage(page).build()).series.toMangasPage(site)
    }

    private fun HttpUrl.Builder.addPage(page: Int) = apply { if (page > 1) addQueryParameter("page", page.toString()) }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.substringAfter('.') != baseUrl.toHttpUrl().host.substringAfter('.')) return null
        // Nothing in the address tells a series from the other pages
        val slug = getProps<LinkProps>(baseUrl.toHttpUrl().resolve(url.encodedPath)!!).series?.slug ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().newBuilder().addPathSegment(manga.url).build().toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val props = getProps<SeriesProps>(getMangaUrl(manga).toHttpUrl())
        return SMangaUpdate(props.series.toSManga(baseUrl.toHttpUrl()), props.episodes.map { it.toSChapter(manga.url) })
    }

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(chapter.memo.getString("series"))
        .addPathSegment(chapter.url)
        .build().toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = getChapterUrl(chapter).toHttpUrl()
        return getProps<EpisodeProps>(url).images.mapIndexed { index, image -> Page(index, imageUrl = url.resolve(image.url)!!.toString()) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = getProps<ListProps>(baseUrl.toHttpUrl()).genres.toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList<Filter<*>> {
            add(TypeFilter())
            add(StatusFilter())
            add(SortFilter())
            data?.let { add(GenreFilter(it.parseAs())) }
            add(Filter.Separator())
            add(Filter.Header("랭킹은 다른 필터 없이 상위 50개 작품을 보여 줍니다"))
            add(RankingFilter())
        },
    )

    // Pages come as data alone, and lists past their first page, for the version of the site that its script runs
    @Volatile
    private var version: String? = null

    private suspend inline fun <reified T> getProps(url: HttpUrl): T = getData(url).parseAs<InertiaPage<T>>().props

    private suspend fun getData(url: HttpUrl): Response {
        version?.let { current ->
            try {
                return getData(url, current)
            } catch (e: HttpException) {
                // The site has been updated since
                if (e.code != 409) throw e
            }
        }
        val current = client.get(baseUrl, Fetch.DOCUMENT).asJsoup().selectFirst("#app")!!.attr("data-page").parseAs<SiteVersion>().version
        version = current
        return getData(url, current)
    }

    private suspend fun getData(url: HttpUrl, version: String): Response {
        val headers = headersBuilder()
            .set("X-Inertia", "true")
            .set("X-Inertia-Version", version)
            .build()
        return client.get(url, headers, Fetch.XHR)
    }
}
