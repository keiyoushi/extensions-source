package eu.kanade.tachiyomi.multisrc.mangak

import android.content.SharedPreferences
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock

abstract class MangaKSource :
    KeiSource(),
    ConfigurableSource {

    override val supportsFilterFetching = true
    override val supportsRelatedMangas = true
    protected open val apiUrl: String
        get() = "https://api." + baseUrl.toHttpUrl().host

    protected open val preferences: SharedPreferences by getPreferencesLazy()

    // qvzr image retries in the site reader's order
    private fun imageRetryInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.matches(IMAGE_RETRY_HOST_REGEX)) return chain.proceed(request)

        val urls = listOf(
            request.url,
            request.url.newBuilder().setQueryParameter("v", "1").build(),
            request.url.newBuilder().host(FALLBACK_IMAGE_HOST).build(),
        )
        for (url in urls.dropLast(1)) {
            val response = try {
                chain.proceed(request.newBuilder().url(url).build())
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                continue
            }
            if (response.isSuccessful) return response
            response.close()
        }
        return chain.proceed(request.newBuilder().url(urls.last()).build())
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = this.addInterceptor(::imageRetryInterceptor)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$apiUrl/titles/search".toHttpUrl().newBuilder().apply {
            addQueryParameter("sort", SORT_VIEWS_TODAY)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", DEFAULT_PAGE_LIMIT)
            addExcludedGenres()
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<DataDto<SearchDataDto>>().data
        return MangasPage(data.items.map { it.toSManga() }, data.pagination.hasNext)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$apiUrl/titles/search".toHttpUrl().newBuilder().apply {
            addQueryParameter("sort", SORT_LATEST)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", DEFAULT_PAGE_LIMIT)
            addExcludedGenres()
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<DataDto<SearchDataDto>>().data
        return MangasPage(data.items.map { it.toSManga() }, data.pagination.hasNext)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/titles/search".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", DEFAULT_PAGE_LIMIT)

            if (query.isNotBlank()) {
                addQueryParameter("q", query.trim().take(QUERY_LENGTH_LIMIT))
            }

            val includedGenres = mutableListOf<String>()
            val excludedGenres = getExcludedGenres().toMutableSet()

            filters.forEach { filter ->
                when (filter) {
                    is GenreList -> {
                        filter.state.forEach { genre ->
                            when (genre.state) {
                                Filter.TriState.STATE_INCLUDE -> {
                                    includedGenres.add(genre.value)
                                    excludedGenres.remove(genre.value)
                                }
                                Filter.TriState.STATE_EXCLUDE -> excludedGenres.add(genre.value)
                                Filter.TriState.STATE_IGNORE -> {}
                            }
                        }
                    }
                    is SortFilter -> filter.selected?.let { addQueryParameter("sort", it) }
                    is ContentRatingFilter -> filter.selected?.let { addQueryParameter("content_rating", it) }
                    is StatusFilter -> filter.selected?.let { addQueryParameter("status", it) }
                    is TypeFilter -> filter.selected?.let { addQueryParameter("type", it) }
                    is DemographicFilter -> filter.selected?.let { addQueryParameter("demographic", it) }
                    is FormatFilter -> filter.selected?.let { addQueryParameter("format", it) }
                    is TagFilter -> if (filter.state.isNotBlank()) addQueryParameter("tag", filter.state.toSlug())
                    is AuthorFilter -> if (filter.state.isNotBlank()) addQueryParameter("author", filter.state.toSlug())
                    is MinChapterFilter -> if (filter.state.isNotBlank()) addQueryParameter("min_ch", filter.state)
                    is MaxChapterFilter -> if (filter.state.isNotBlank()) addQueryParameter("max_ch", filter.state)
                    else -> {}
                }
            }

            if (includedGenres.isNotEmpty()) addQueryParameter("genres", includedGenres.joinToString(","))
            if (excludedGenres.isNotEmpty()) addQueryParameter("exclude", excludedGenres.joinToString(","))
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<DataDto<SearchDataDto>>().data
        return MangasPage(data.items.map { it.toSManga() }, data.pagination.hasNext)
    }

    // Entries migrated from MangaBuddy keep their old "#id" suffix
    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().resolve(manga.url)!!
        .newBuilder().fragment(null).build().toString()

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().resolve(chapter.url)!!.toString()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.titleSlug() ?: return null
        return fetchTitleOrNull("$baseUrl/$slug")?.toSManga(includeTags)?.apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val memoId = manga.memo["id"]?.stringOrNull
        val mangaSlug = baseUrl.toHttpUrl().resolve(manga.url)!!.titleSlug()!!
        val resolved = if (memoId == null) fetchTitle(getMangaUrl(manga)) else null

        return SMangaUpdate(
            manga = {
                when {
                    resolved != null -> resolved.toSManga(includeTags, manga.url)
                    fetchDetails -> fetchTitle(getMangaUrl(manga)).toSManga(includeTags, manga.url)
                    else -> manga
                }
            },
            chapters = { if (fetchChapters) fetchChaptersByApiId(memoId ?: resolved!!.id, mangaSlug) else chapters },
        )
    }

    private suspend fun fetchTitle(url: String): InitialMangaDto = fetchTitleOrNull(url) ?: throw Exception("Could not find manga details")

    private suspend fun fetchTitleOrNull(url: String): InitialMangaDto? = client.get(url, Fetch.DOCUMENT)
        .extractNextJs<MangaPageDto> { it is JsonObject && "pageProps" in it }
        ?.pageProps?.initialManga

    private suspend fun fetchChaptersByApiId(id: String, mangaSlug: String): List<SChapter> {
        val url = apiUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("titles/$id/chapters")
            // The chapter list is cached at the edge for a day
            addQueryParameter("cv", Clock.System.now().toEpochMilliseconds().toString())
        }.build()
        return client.get(url, Fetch.XHR).parseAs<DataDto<ChapterDataDto>>().data.chapters.map { it.toSChapter(mangaSlug) }
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = manga.memo["id"]?.stringOrNull
            ?: fetchTitle(getMangaUrl(manga)).id
        val url = "$apiUrl/recommendations".toHttpUrl().newBuilder().apply {
            addPathSegment(id)
            addExcludedGenres()
        }.build()

        return client.get(url, Fetch.XHR).parseAs<DataDto<List<MangaItemDto>>>().data.map { it.toSManga() }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val response = client.get(chapterUrl, Fetch.DOCUMENT)
        val dto = response.extractNextJs<ChapterPageDto> {
            it is JsonObject && "pageProps" in it
        }

        val initialChapter = dto?.pageProps?.initialChapter
        val images = initialChapter?.images?.ifEmpty { null }
            ?: initialChapter?.pages?.map { it.url }?.ifEmpty { null }
            ?: throw Exception("Could not find pages")

        return images.mapIndexed { index, url ->
            Page(index, imageUrl = url)
        }
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR).parseAs<JsonElement>()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = getGenreList(data, getExcludedGenres())

        val filters = mutableListOf<Filter<*>>(
            SortFilter(),
            ContentRatingFilter(),
            StatusFilter(),
            TypeFilter(),
            DemographicFilter(),
            FormatFilter(),
            Filter.Separator(),
            AuthorFilter(),
            MinChapterFilter(),
            MaxChapterFilter(),
            TagFilter(),
        )
        if (genres.isNotEmpty()) {
            filters.add(Filter.Separator())
            filters.add(GenreList(genres))
        }
        return FilterList(filters)
    }

    // The site's author and tag params are lowercase slugs: uppercase or spaces make the
    // backend ignore the filter and return the whole catalogue.
    private fun String.toSlug() = lowercase().replace(SLUG_DROP_REGEX, "").trim().replace(WHITESPACE_REGEX, "-")

    // Series paths: "/<slug>" or "/titles/<id>-<slug>"; ids hold no "-"
    private fun HttpUrl.titleSlug(): String? = when (val first = pathSegments.first()) {
        "" -> null
        "titles" -> pathSegments.getOrNull(1)?.substringAfter('-', "")?.ifEmpty { null }
        else -> first
    }

    private fun getExcludedGenres(): Set<String> = preferences.getStringSet(PREF_EXCLUDED_GENRES_KEY, emptySet()) ?: emptySet()

    private fun HttpUrl.Builder.addExcludedGenres() {
        val excludedGenres = getExcludedGenres()
        if (excludedGenres.isNotEmpty()) {
            addQueryParameter("exclude", excludedGenres.joinToString(","))
        }
    }

    protected open val includeTags: Boolean
        get() = preferences.getBoolean(PREF_INCLUDE_TAGS_KEY, PREF_INCLUDE_TAGS_DEFAULT)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_INCLUDE_TAGS_KEY
            title = "Include tags in genre list"
            summary = "Include tags alongside genres in manga details"
            setDefaultValue(PREF_INCLUDE_TAGS_DEFAULT)
        }.let(screen::addPreference)

        val genres = getFilterList().firstInstanceOrNull<GenreList>()?.state.orEmpty()
        MultiSelectListPreference(screen.context).apply {
            key = PREF_EXCLUDED_GENRES_KEY
            title = "Excluded genres"
            summary = if (genres.isEmpty()) {
                "Open search filters in the browse screen once to load and sync genres."
            } else {
                "Select genres to always exclude from search and browse results."
            }
            entries = genres.map { it.name }.toTypedArray()
            entryValues = genres.map { it.value }.toTypedArray()
            setDefaultValue(emptySet<String>())
        }.let(screen::addPreference)
    }

    companion object {
        private const val PREF_EXCLUDED_GENRES_KEY = "pref_blacklist"
        private const val PREF_INCLUDE_TAGS_KEY = "pref_include_tags"

        private const val PREF_INCLUDE_TAGS_DEFAULT = false
        private const val FALLBACK_IMAGE_HOST = "rx.rzyn.net"
        private const val DEFAULT_PAGE_LIMIT = "24"
        private const val QUERY_LENGTH_LIMIT = 50
        private const val SORT_VIEWS_TODAY = "views_today"
        private const val SORT_LATEST = "latest"

        private val IMAGE_RETRY_HOST_REGEX = """rx\.qvzr[a-z]\.org""".toRegex()
        private val SLUG_DROP_REGEX = """[^a-z0-9\s-]""".toRegex()
        private val WHITESPACE_REGEX = """\s+""".toRegex()
    }
}
