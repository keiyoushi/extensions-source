package eu.kanade.tachiyomi.extension.en.fropi

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Fropi :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    // Covers and page images are hotlink-protected on the CDN: they need the site as Referer
    override val imageFetch: Fetch get() = Fetch.IMAGE.from(baseUrl)

    override val supportsFilterFetching: Boolean get() = true

    override val supportsRelatedMangas: Boolean get() = true

    private val siteUrl: HttpUrl get() = baseUrl.toHttpUrl()

    private fun apiUrl(path: String): HttpUrl = siteUrl.newBuilder().host("api." + siteUrl.host).encodedPath("/v1/$path").build()

    // The API's page size default is 24; the site's catalog asks for 50
    private fun seriesUrl(): HttpUrl.Builder = apiUrl("series").newBuilder().addQueryParameter("limit", "$PAGE_SIZE")

    override suspend fun getPopularMangaList(page: Int): MangasPage = seriesPage(seriesUrl().addQueryParameter("sort", "popularity").build(), page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = updatesPage(apiUrl("updates").newBuilder().addQueryParameter("limit", "$PAGE_SIZE").build(), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val builder = seriesUrl()
        query.trim().takeIf { it.isNotEmpty() }?.let { builder.addQueryParameter("q", it) }
        filters.filterIsInstance<UrlFilter>().forEach { it.addTo(builder) }
        return seriesPage(builder.build(), page)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) client.get(apiUrl("series/${manga.url}"), Fetch.XHR).parseAs<SeriesDto>().toSManga() else manga
        },
        chapters = {
            if (fetchChapters) chapterList(manga.url) else chapters
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, id) = chapter.url.split("/", limit = 2)
        val detail = client.get(apiUrl("series/$slug/chapters/$id"), Fetch.XHR).parseAs<ChapterDetailDto>()
        return detail.pages.mapIndexed { index, page -> Page(index, imageUrl = page.url) }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != siteUrl.host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "series" || segments.size < 2) return null
        val response = client.get(apiUrl("series/${segments[1]}"), Fetch.XHR, ensureSuccess = false)
        if (!response.isSuccessful) {
            response.close()
            return null
        }
        return response.parseAs<SeriesDto>().toSManga().apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, id) = chapter.url.split("/", limit = 2)
        return "$baseUrl/series/$slug/chapter/$id"
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(apiUrl("series/${manga.url}/similar"), Fetch.XHR).parseAs<SimilarDto>().items.map { it.series.toSManga() }

    override suspend fun fetchFilterData(): JsonElement = client.get(apiUrl("genres"), Fetch.XHR).parseAs<GenresDto>().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<GenresDto>()?.items.orEmpty()
        return FilterList(
            listOfNotNull(
                SortFilter(),
                genres.takeIf { it.isNotEmpty() }?.let { GenreFilter(it) },
                TypeFilter(),
                StatusFilter(),
                AgeRatingFilter(),
                YearFilter(),
                RatingFilter(),
                NumberFilter("Chapters from", "minChapters"),
                NumberFilter("Chapters to", "maxChapters"),
            ),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Show locked chapters"
            summary = "Chapters that cost coins to unlock"
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    // The API pages with an opaque cursor: the cursor that opens the page after the last fetched one
    private val seriesCursor = PageCursor()
    private val updatesCursor = PageCursor()

    private class PageCursor {
        var query: String? = null
        var page = 0
        var cursor: String? = null
    }

    private suspend inline fun <reified T> cursorPage(url: HttpUrl, page: Int, cache: PageCursor): PagedDto<T>? {
        var current = url
        if (page == 1) {
            cache.query = null
            cache.page = 0
            cache.cursor = null
        } else {
            val cached = cache.cursor.takeIf { cache.query == url.toString() && cache.page == page - 1 }
            current = if (cached != null) {
                url.newBuilder().setQueryParameter("cursor", cached).build()
            } else {
                repeat(page - 1) {
                    val next = client.get(current, Fetch.XHR).parseAs<PagedDto<T>>().nextCursor ?: return null
                    current = current.newBuilder().setQueryParameter("cursor", next).build()
                }
                current
            }
        }
        val dto = client.get(current, Fetch.XHR).parseAs<PagedDto<T>>()
        cache.query = url.toString()
        cache.page = page
        cache.cursor = dto.nextCursor
        return dto
    }

    private suspend fun seriesPage(url: HttpUrl, page: Int): MangasPage {
        val dto = cursorPage<SeriesDto>(url, page, seriesCursor) ?: return MangasPage(emptyList(), false)
        return MangasPage(dto.items.map { it.toSManga() }, dto.nextCursor != null)
    }

    private suspend fun updatesPage(url: HttpUrl, page: Int): MangasPage {
        val dto = cursorPage<UpdateDto>(url, page, updatesCursor) ?: return MangasPage(emptyList(), false)
        return MangasPage(dto.items.map { it.series.toSManga() }, dto.nextCursor != null)
    }

    private suspend fun chapterList(slug: String): List<SChapter> {
        val base = apiUrl("series/$slug/chapters").newBuilder().addQueryParameter("limit", "$PAGE_SIZE").build()
        val chapters = buildList {
            var cursor: String? = null
            do {
                val url = cursor?.let { base.newBuilder().setQueryParameter("cursor", it).build() } ?: base
                val dto = client.get(url, Fetch.XHR).parseAs<PagedDto<ChapterDto>>()
                addAll(dto.items)
                cursor = dto.nextCursor
            } while (cursor != null)
        }
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        return chapters.filter { showLocked || !it.access.locked }.map { it.toSChapter(slug) }
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val PREF_SHOW_LOCKED = "show_locked"
    }
}
