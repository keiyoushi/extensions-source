package eu.kanade.tachiyomi.extension.en.magusmanga

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MagusManga :
    KeiSource(),
    ConfigurableSource {

    override val supportsFilterFetching = true

    private val preferences by getPreferencesLazy()

    private val showLocked get() = preferences.getBoolean(PREF_SHOW_LOCKED, false)

    private val apiUrl get() = baseUrl.toHttpUrl().let { it.newBuilder().host("api.${it.host}").encodedPath("/api").build() }

    override fun OkHttpClient.Builder.configureClient() = apply {
        // API allows 60 requests per 30 s per route and blocks the IP for 30 s past that
        rateLimit(3, 2.seconds) { it.host == apiUrl.host }
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter("popular")))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter("latest")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmedQuery = query.trim()
        val url = apiUrl.newBuilder().addPathSegments("v1/series").apply {
            if (trimmedQuery.isNotEmpty()) {
                // The API rejects queries shorter than 2 characters
                if (trimmedQuery.length < 2) return MangasPage(emptyList(), false)
                addPathSegment("search")
                addQueryParameter("q", trimmedQuery)
                // Search pages overlap at the default size
                addQueryParameter("perPage", "100")
            } else {
                filters.firstInstanceOrNull<SortFilter>()?.let {
                    addQueryParameter("sort", it.value)
                    addQueryParameter("order", it.order)
                }
                filters.firstInstanceOrNull<StatusFilter>()?.value?.let { addQueryParameter("status", it) }
                filters.firstInstanceOrNull<TypeFilter>()?.value?.let { addQueryParameter("type", it) }
                filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genre", it) }
            }
            addQueryParameter("page", page.toString())
        }.build()

        val data = client.get(url, Fetch.XHR.from("/browse")).parseAs<SeriesPageDto>()
        val mangas = data.data.filterNot { it.isNovel }.map { it.toSManga() }

        return MangasPage(mangas, data.next != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null

        return getMangaDetails(slug).takeUnless { it.isNovel }?.toSManga(baseUrl)?.apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug

        return SMangaUpdate(
            manga = { if (fetchDetails) getMangaDetails(slug).toSManga(baseUrl) else manga },
            chapters = { if (fetchChapters) getChapterList(slug) else chapters },
        )
    }

    private suspend fun getMangaDetails(slug: String): SeriesDetailsDto {
        val url = apiUrl.newBuilder().addPathSegments("v1/series").addPathSegment(slug).build()
        return client.get(url, Fetch.XHR.from(seriesUrl(slug))).parseAs()
    }

    private suspend fun getChapterList(slug: String): List<SChapter> {
        val chapters = mutableListOf<ChapterDto>()
        var cursor: String? = null
        do {
            val url = apiUrl.newBuilder()
                .addPathSegments("v2/series")
                .addPathSegment(slug)
                .addPathSegment("chapters")
                .addQueryParameter("limit", "100")
                .apply { cursor?.let { addQueryParameter("cursor", it) } }
                .build()
            val data = client.get(url, Fetch.XHR.from(seriesUrl(slug))).parseAs<ChapterPageDto>()
            chapters += data.data
            cursor = data.nextCursor
        } while (cursor != null)

        return chapters
            .filter { showLocked || !it.requiresPurchase }
            .map { it.toSChapter(slug) }
    }

    override fun getMangaUrl(manga: SManga) = seriesUrl(manga.slug)

    private fun seriesUrl(slug: String) = baseUrl.toHttpUrl().newBuilder().addPathSegment("series").addPathSegment(slug).build().toString()

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl${chapter.url}".toHttpUrl().newBuilder().fragment(null).build().toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val (seriesSlug, chapterSlug) = chapterUrl.toHttpUrl().pathSegments.drop(1)
        val url = apiUrl.newBuilder()
            .addPathSegments("v1/series")
            .addPathSegment(seriesSlug)
            .addPathSegment("chapters")
            .addPathSegment(chapterSlug)
            .build()
        val images = client.get(url, Fetch.XHR.from(chapterUrl)).parseAs<ChapterImagesDto>().images

        // Imported chapters list their pages out of order; the file names hold the real order
        val urls = images.sortedBy { it.order }.map { it.url.toHttpUrl() }
        val numbers = urls.map { PAGE_NUMBER_REGEX.find(it.pathSegments.last())?.groupValues?.get(1)?.toInt() }
        val sorted = if (null in numbers) urls else urls.zip(numbers).sortedBy { it.second }.map { it.first }

        return sorted.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl.toString()) }
    }

    override suspend fun fetchFilterData(): JsonElement {
        val url = apiUrl.newBuilder().addPathSegments("v1/series/genres").build()
        return client.get(url, Fetch.XHR.from("/browse")).parseAs()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter("popular"))
            add(StatusFilter())
            add(TypeFilter())
            data?.parseAs<List<GenreDto>>()?.takeIf { it.isNotEmpty() }?.let { add(GenreFilter(it.map { genre -> genre.name to genre.slug })) }
        },
    )

    // Iken stored "slug#id"
    private val SManga.slug get() = url.substringBefore('#')

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Show paid chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        // Iken's key, so the setting carries over
        private const val PREF_SHOW_LOCKED = "pref_show_locked_chapters"
        private val PAGE_NUMBER_REGEX = Regex("""^(?:page-)?(\d{1,6})(?=[._])""")
    }
}
