package eu.kanade.tachiyomi.extension.en.topmanga

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.MirrorPreferences
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Topmanga : KeiSource() {

    private val apiUrl get() = "$baseUrl/api/app/v1"

    private val preferences by getPreferencesLazy()

    // The site limits chapter reads per install id (12 a minute); without one it only returns the first pages.
    private val installId: String by lazy {
        preferences.getString(INSTALL_ID_PREF, null) ?: UUID.randomUUID().toString().also {
            preferences.edit().putString(INSTALL_ID_PREF, it).apply()
        }
    }

    override fun Headers.Builder.configureHeaders(): Headers.Builder = add("X-App-Install", installId)

    // Stays under the site's chapter limit so downloads queue instead of failing with 429.
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(permits = 10, period = 1.minutes, interval = 3.seconds) { it.isChapterApi() }
        .rateLimit(permits = 3, period = 1.seconds) { it.encodedPath.startsWith("/api/app/") }

    private fun HttpUrl.isChapterApi() = encodedPath.startsWith("/api/app/v1/series/") && pathSize == 6

    // Domains get blocked in some countries: the first one that answers from the reader's network goes first.
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val lookup = client.newBuilder().callTimeout(3, TimeUnit.SECONDS).build()
        val known = (fetchableBaseUrl as MirrorPreferences).mirrors.map { it.second }
        for (url in (listOf(baseUrl) + known).distinct()) {
            val listed = try {
                lookup.get("$url/api/app/v1/mirrors", Fetch.XHR).parseAs<MirrorsDto>().urls
            } catch (_: Exception) {
                continue
            }
            return listOf(url) + (listed - url)
        }
        return emptyList()
    }

    override suspend fun getPopularManga(page: Int): MangasPage = getList("sort=popular", page)

    override suspend fun getLatestUpdates(page: Int): MangasPage = getList("sort=latest", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$apiUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query.trim())
                .addQueryParameter("page", page.toString())
                .build()
            return client.get(url, Fetch.XHR).parseAs<ListDto>().toMangasPage()
        }
        val kind = filters.firstInstanceOrNull<KindFilter>()?.toUriPart().orEmpty()
        if (kind.isNotEmpty()) return getList("kind=$kind", page)
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "popular"
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart().orEmpty()
        return getList(if (genre.isNotEmpty() && sort !in NO_GENRE_SORTS) "sort=$sort&genre=$genre" else "sort=$sort", page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] != "manga" || segments[1].isEmpty()) return null
        return getSeries(segments[1]).toSManga()
    }

    private suspend fun getList(params: String, page: Int): MangasPage = client.get("$apiUrl/list?$params&page=$page", Fetch.XHR).parseAs<ListDto>().toMangasPage()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url)
        return SMangaUpdate(series.toSManga(), series.chapters.map { it.toSChapter(manga.url) })
    }

    override val supportsRelatedMangas = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> = getSeries(manga.url).similar.map { it.toSManga() }

    private suspend fun getSeries(slug: String): SeriesDto = client.get("$apiUrl/series/$slug", Fetch.XHR).parseAs<SeriesDto>()

    override fun getChapterUrl(chapter: SChapter): String {
        val slug = chapter.url.substringBefore('/')
        val number = chapter.url.substringAfter('/')
        return "$baseUrl/manga/$slug/chapter-${number.replace('.', '-')}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$apiUrl/series/${chapter.url}", Fetch.XHR.from(getChapterUrl(chapter)))
        .parseAs<PagesDto>()
        .toPages()

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR).parseAs<List<GenreDto>>().map { it.slug }.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<String>>().orEmpty()
        return FilterList(
            Filter.Header("Search text ignores the filters. Coming soon, Featured and Top are single lists without genre"),
            SortFilter(),
            if (genres.isEmpty()) Filter.Header("Genres load after the first visit") else GenreFilter(genres),
            Filter.Separator(),
            Filter.Header("Type ignores the sort and genre"),
            KindFilter(),
        )
    }

    companion object {
        private const val INSTALL_ID_PREF = "install_id"
    }
}
