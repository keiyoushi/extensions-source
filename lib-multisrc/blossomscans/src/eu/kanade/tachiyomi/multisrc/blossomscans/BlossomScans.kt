package eu.kanade.tachiyomi.multisrc.blossomscans

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getBooleanOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getString
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

abstract class BlossomScans :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val hidePremium: Boolean
        get() = preferences.getBoolean(PREF_HIDE_PREMIUM, true)

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(2)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_PREMIUM
            title = "Masquer les chapitres premium"
            summary = "Masquer les chapitres verrouillés en accès anticipé payant"
            setDefaultValue(true)
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = seriesPage(page, sort = "popularity")

    override suspend fun getLatestMangaList(page: Int): MangasPage = seriesPage(page, sort = "recent")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "popularity"
        val status = filters.firstInstanceOrNull<StatusFilter>()?.toUriPart().orEmpty()
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart().orEmpty()
        return seriesPage(page, query.trim(), sort, status, genres)
    }

    private suspend fun seriesPage(
        page: Int,
        query: String = "",
        sort: String,
        status: String = "",
        genres: String = "",
    ): MangasPage {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", PAGE_SIZE.toString())
            addQueryParameter("sort", sort)
            if (query.isNotBlank()) {
                addQueryParameter("search", query)
            }
            if (status.isNotBlank()) {
                addQueryParameter("status", status)
            }
            if (genres.isNotBlank()) {
                addQueryParameter("genres", genres)
            }
        }.build()

        val response = client.get(url, Fetch.XHR).parseAs<SeriesListResponse>()
        val mangas = response.data.map { it.toSManga(baseUrl) }
        return MangasPage(mangas, response.pagination.page < response.pagination.totalPages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host) {
            return null
        }
        if (url.pathSegments.getOrNull(0)?.lowercase() != "serie") {
            return null
        }
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply { this.url = slug }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/serie/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/serie/${chapter.memo.getString("mangaSlug")}/chapitre/${chapter.memo.getString("number")}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = fetchSeries(manga.url)
        return SMangaUpdate(
            details.toSManga(baseUrl),
            details.chapters.filterNot { it.isLocked && hidePremium }.map { it.toSChapter(details.slug, details.scanlators) },
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = manga.memo.getStringOrNull("id") ?: fetchSeries(manga.url).id
        return client.get("$baseUrl/api/recommendations?seriesId=$id&limit=$RELATED_LIMIT", Fetch.XHR)
            .parseAs<List<SeriesDto>>()
            .map { it.toSManga(baseUrl) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBooleanOrNull("locked") == true) {
            return emptyList()
        }
        val details = fetchSeries(chapter.memo.getString("mangaSlug"))
        val entry = details.chapters.firstOrNull { it.chapterId == chapter.url } ?: return emptyList()
        return entry.pageUrls(baseUrl).mapIndexed { index, imageUrl ->
            Page(index, url = getChapterUrl(chapter), imageUrl = imageUrl)
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/genres", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<String>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter(name))
                add(StatusFilter())
                if (genres.isNotEmpty()) {
                    add(GenreFilter(genres))
                }
            },
        )
    }

    private suspend fun fetchSeries(slug: String): SeriesDetailsDto = client.get("$baseUrl/api/series/$slug", Fetch.XHR).parseAs()

    companion object {
        private const val PREF_HIDE_PREMIUM = "pref_hide_premium"
        private const val PAGE_SIZE = 36
        private const val RELATED_LIMIT = 12
    }
}
