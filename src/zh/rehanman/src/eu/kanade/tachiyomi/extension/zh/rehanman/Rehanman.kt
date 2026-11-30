package eu.kanade.tachiyomi.extension.zh.rehanman

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response

@Source
abstract class Rehanman : KeiSource() {

    override val supportsLatest = false

    override val supportsFilterFetching = true

    private val apiUrl = "https://api.rehanman.com/manga-graphql"

    private val cdnUrl = "https://img.rehanman.com/uploads/data/china18sky"

    override suspend fun getPopularManga(page: Int): MangasPage = getEntries(page, "new")

    override suspend fun getLatestUpdates(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.uid
        return when {
            query.isNotBlank() -> getEntries(page, "search", key = query.trim())
            genre != null -> getEntries(page, "genres", genre = genre)
            else -> getEntries(page, "new")
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "webtoon") return null
        val id = url.pathSegments.getOrNull(1) ?: return null
        return getEntry(ENTRY_QUERY, id)?.toSManga(cdnUrl)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/${manga.url}"

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val entry = getEntry(ENTRY_QUERY, manga.url)!!
        return SMangaUpdate(entry.toSManga(cdnUrl), entry.toSChapterList())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (id, _, number) = chapter.url.removePrefix("/webtoon/").split("/")
        val index = number.removePrefix("ch-").toInt() - 1
        val images = getEntry(PAGES_QUERY, id)?.chapterImages(index).orEmpty()
        return images.mapIndexed { i, path -> Page(i, imageUrl = "$cdnUrl/$path") }
    }

    override suspend fun fetchFilterData(): JsonElement = graphQL(GENRES_QUERY, GenresVariables(100))
        .parseGraphQLAs<GenresResponse>().genres
        .filter { it.uid.isNotBlank() }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>() ?: return FilterList()
        return FilterList(
            Filter.Header("文字搜索时忽略分类"),
            GenreFilter(genres),
        )
    }

    private suspend fun getEntries(page: Int, type: String, key: String? = null, genre: String? = null): MangasPage {
        val inputs = EntriesInput(type, key, genre, genre?.let(::listOf), page, 30, adult = true, isHide = false)
        val entries = graphQL(ENTRIES_QUERY, EntriesVariables(inputs)).parseGraphQLAs<EntriesResponse>().entries
        return MangasPage(entries.docs.map { it.toSManga(cdnUrl) }, page < entries.totalPages)
    }

    private suspend fun getEntry(query: String, id: String): Entry? = graphQL(query, EntryVariables(EntryInput(id))).parseGraphQLAs<EntryResponse>().entry

    private suspend inline fun <reified V : Any> graphQL(query: String, variables: V): Response = client.post(apiUrl, Fetch.XHR, graphQLBody(query = query, variables = variables))
}
