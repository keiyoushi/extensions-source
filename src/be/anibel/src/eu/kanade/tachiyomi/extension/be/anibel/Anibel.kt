package eu.kanade.tachiyomi.extension.be.anibel

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getString
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody

@Source
abstract class Anibel : KeiSource() {

    private suspend inline fun <reified T> graphQL(body: RequestBody): T = client.post("$baseUrl/graphql", Fetch.XHR, body)
        .parseGraphQLAs<ResultDto<T>>().result

    // The ranking has no pages, only a limit
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val ranking = graphQL<List<MangaDto>>(graphQLBody(POPULAR_QUERY))
        return MangasPage(ranking.map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val variables = LatestVariables(offset = (page - 1) * PAGE_SIZE)
        return graphQL<MangaListDto>(graphQLBody(LATEST_QUERY, variables = variables)).toMangasPage(page)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val variables = SearchVariables(offset = (page - 1) * PAGE_SIZE, filters = filters.toMediaFilters(query))
        return graphQL<MangaListDto>(graphQLBody(SEARCH_QUERY, variables = variables)).toMangasPage(page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = graphQL<MangaDetailsDto>(graphQLBody(DETAILS_QUERY, variables = DetailsVariables(manga.url)))
        return SMangaUpdate(details.toSManga(), details.toSChapterList())
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.memo.getString(MANGA_SLUG)}/read/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val variables = PagesVariables(chapter.memo.getString(MANGA_SLUG), chapter.url.toDouble())
        return graphQL<PagesDto>(graphQLBody(PAGES_QUERY, variables = variables)).toPageList()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = graphQL(graphQLBody(FILTERS_QUERY))

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOf(StatusFilter(), TypeFilter()) + data?.parseAs<FilterOptionsDto>()?.toFilters().orEmpty(),
    )
}
