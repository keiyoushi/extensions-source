package eu.kanade.tachiyomi.extension.ar.dilar

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Dilar : KeiSource() {

    // Popular

    override suspend fun getPopularManga(page: Int): MangasPage {
        val response = client.get("$baseUrl/api/rankings", Fetch.XHR)
        val data = response.parseAs<RankingsDto>()
        val entries = data.topSeries
            .filterNot { it.isNovel() }
            .map { it.toSManga() }
        return MangasPage(entries, false)
    }

    // Latest

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val response = client.get("$baseUrl/api/series?page=$page", Fetch.XHR)
        val data = response.parseAs<SeriesListDto>()
        val entries = data.series
            .filterNot { it.isNovel() }
            .map { it.toSManga() }
        return MangasPage(entries, data.hasNextPage)
    }

    // Search

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val type = filters.firstInstanceOrNull<TypeFilter>()
        val categories = filters.filterIsInstance<CategoryFilter>()
        val body = SearchRequestDto(
            query = query,
            page = page,
            seriesType = IncludeExcludeDto(type?.included.orEmpty(), type?.excluded.orEmpty() + NOVEL_TYPE),
            categories = IncludeExcludeDto(
                categories.flatMap { it.included }.map(String::toInt),
                categories.flatMap { it.excluded }.map(String::toInt),
            ),
            oneshot = filters.firstInstanceOrNull<OneshotFilter>()?.state ?: false,
            storyStatus = IncludeExcludeDto(filters.firstInstanceOrNull<StoryStatusFilter>()?.checked.orEmpty(), emptyList()),
            translationStatus = IncludeExcludeDto(filters.firstInstanceOrNull<TranslationStatusFilter>()?.checked.orEmpty(), emptyList()),
            over17 = filters.firstInstanceOrNull<Over17Filter>()?.toValue(),
        ).toJsonRequestBody()
        val response = client.post("$baseUrl/api/search/filter", Fetch.XHR, body)
        val data = response.parseAs<SearchListDto>()

        return MangasPage(data.rows.map { it.toSManga() }, data.hasNextPage)
    }

    // Filters

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$baseUrl/api/categories", Fetch.XHR)
        .parseAs<List<CategoryGroupDto>>()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOf(
            TypeFilter(),
            StoryStatusFilter(),
            TranslationStatusFilter(),
            OneshotFilter(),
            Over17Filter(),
        ) + data?.parseAs<List<CategoryGroupDto>>().orEmpty().map { group ->
            CategoryFilter(group.name, group.categories.map { it.name to it.id })
        },
    )

    // Details & Chapters

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = coroutineScope {
        val mangaDeferred = async {
            if (!fetchDetails) return@async manga
            client.get("$baseUrl/api/series/${manga.getMangaId()}", Fetch.XHR)
                .parseAs<SeriesDto>()
                .toSManga()
        }

        val chaptersDeferred = async {
            if (!fetchChapters) return@async chapters
            val response = client.get("$baseUrl/api/series/${manga.getMangaId()}/chapters", Fetch.XHR)
            response.parseAs<ChapterListDto>().chapters.flatMap { chapter ->
                chapter.releases.map { it.toSChapter(chapter, manga.url) }
            }.sortedByDescending { it.chapter_number }
        }

        SMangaUpdate(mangaDeferred.await(), chaptersDeferred.await())
    }

    // Pages

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("reader")
        .addPathSegments(chapter.url.substringBeforeLast("#"))
        .addQueryParameter("release", chapter.url.substringAfterLast("#"))
        .build()
        .toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Decryption keeps rotating, so let the reader render and read back the image URLs it sets
        var previous = -1
        val images = runWebView<List<String>> {
            domStorageEnabled = true
            blockImages = true
            userAgent = headers["User-Agent"]!!
            poll {
                evaluateJs(RENDERED_PAGES_SCRIPT) { value ->
                    val urls = value.parseAs<List<String>>()
                    if (urls.isNotEmpty() && urls.size == previous) resolve(urls)
                    previous = urls.size
                }
            }
            loadUrl(getChapterUrl(chapter))
        }
        return images.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    // common

    private fun SManga.getMangaId(): String = this.url.substringBeforeLast("/")

    fun createThumbnail(mangaId: String, cover: String): String {
        val thumbnail = "large_${cover.substringBeforeLast(".")}.webp"

        return "$baseUrl/uploads/manga/cover/$mangaId/$thumbnail"
    }

    companion object {
        private const val RENDERED_PAGES_SCRIPT = "Array.from(document.querySelectorAll('img[src*=\"/uploads/releases/\"]'), img => img.src)"
        private const val NOVEL_TYPE = "99"
    }
}
