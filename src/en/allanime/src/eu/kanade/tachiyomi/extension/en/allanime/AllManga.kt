package eu.kanade.tachiyomi.extension.en.allanime

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.GraphQLException
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.double
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import kotlin.time.Duration.Companion.seconds

@Source
abstract class AllManga :
    KeiSource(),
    ConfigurableSource {
    private val apiDomain = "api.mkissa.net"

    private val apiUrl = "https://$apiDomain/api"

    private val siteHosts get() = setOf(baseUrl.toHttpUrl().host, "allmanga.to")

    private val apiHeaders get() = headersBuilder().set("x-build-id", BUILD_ID).build()

    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(1) { it.host == apiDomain }
    }

    override fun getHomeUrl(): String = "$baseUrl/manga"

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val payload = graphQLBody(
            query = POPULAR_QUERY,
            variables = PopularVariables(
                type = "manga",
                size = LIMIT,
                dateRange = 0,
                page = page,
                allowAdult = preferences.allowAdult,
                allowUnknown = false,
            ),
        )

        val mangas = fetchGraphQL<PopularData>(payload).popular!!.mangas

        return MangasPage(mangas.mapNotNull { it.manga?.toSManga() }, mangas.size == LIMIT)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val payload = graphQLBody(
            query = SEARCH_QUERY,
            variables = SearchVariables(
                search = SearchPayload(
                    query = query.replace(unsearchableRegex, " ").trim().ifEmpty { null },
                    sortBy = filters.firstInstanceOrNull<SortFilter>()?.getValue(),
                    genres = filters.firstInstanceOrNull<GenreFilter>()?.included,
                    excludeGenres = filters.firstInstanceOrNull<GenreFilter>()?.excluded,
                    isManga = true,
                    allowAdult = preferences.allowAdult,
                    allowUnknown = false,
                ),
                size = LIMIT,
                page = page,
                translationType = "sub",
                countryOrigin = filters.firstInstanceOrNull<CountryFilter>()?.getValue() ?: "ALL",
            ),
        )

        val mangas = fetchGraphQL<SearchData>(payload).mangas!!.edges

        return MangasPage(mangas.map(SearchManga::toSManga), mangas.size == LIMIT)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host !in siteHosts || url.pathSegments[0] !in mangaPaths) return null
        val id = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null

        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
            .apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.id}?fromSearch=1"

    // Entries added before 1.6 store /manga/$id/$slug
    private val SManga.id get() = if (url.startsWith("/")) url.split("/")[2] else url

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val mangaId = manga.id
        val legacySlug = if (manga.url.startsWith("/")) manga.url.split("/")[3] else null

        val payload = graphQLBody(
            query = UPDATE_QUERY,
            variables = MangaUpdateVariables(
                mangaId,
                "manga@$mangaId",
                // Manga = null for some if not present
                mapOf(
                    "fromSearch" to true,
                    "allowAdult" to true,
                ),
            ),
        )

        val data = fetchGraphQL<MangaUpdateData>(payload)
        val mangaData = data.manga ?: throw Exception("Manga not found")
        val chapterDetails = data.chapterList.associateBy { it.chapterNum.double }

        return SMangaUpdate(
            manga = mangaData.toSManga(),
            chapters = mangaData.availableChaptersDetail.sub.map { chapterNum ->
                chapterDetails.getValue(chapterNum.toDouble()).toSChapter(mangaId, legacySlug)
            },
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val related = manga.memo["relatedMangas"]?.parseAs<List<Related>>().orEmpty()
        val genres = manga.memo["genres"]?.parseAs<List<String>>().orEmpty()
        val fewerGenres = genres.shuffled().take((genres.size + 1) / 2)

        if (related.isEmpty() && genres.isEmpty()) return emptyList()

        fun searchPayload(includedGenres: List<String>) = SearchPayload(
            query = null,
            sortBy = null,
            genres = includedGenres.ifEmpty { null },
            excludeGenres = null,
            isManga = true,
            allowAdult = preferences.allowAdult,
            allowUnknown = false,
        )

        val payload = graphQLBody(
            query = RELATED_QUERY,
            variables = RelatedVariables(
                ids = related.map { it.mangaId },
                search = searchPayload(genres),
                fewerGenresSearch = searchPayload(fewerGenres),
                size = LIMIT,
                translationType = "sub",
            ),
        )

        val data = fetchGraphQL<RelatedData>(payload)

        val sameGenres = if (genres.isEmpty()) emptyList() else data.search?.edges.orEmpty() + data.fewerGenresSearch?.edges.orEmpty()

        return (data.mangasWithIds.orEmpty() + sameGenres)
            .distinctBy { it.id }
            .map(SearchManga::toSManga)
    }

    // Chapters added before 1.6 store /read/$mangaId/$mangaSlug/chapter-$chapterNum-sub
    private val SChapter.mangaId get() = if (url.startsWith("/")) url.split("/")[2] else memo["mangaId"]!!.string

    private val SChapter.slug get() = if (url.startsWith("/")) url.substringAfterLast("/") else "chapter-$url-sub"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.mangaId}/${chapter.slug}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val variables = PagesVariables(
            mangaId = chapter.mangaId,
            translationType = "sub",
            chapterString = chapter.slug.removeSurrounding("chapter-", "-sub"),
            limit = 10,
            offset = 0,
        )

        val data = try {
            fetchPages(variables)
        } catch (e: GraphQLException) {
            if (e.message != "NEED_CAPTCHA") throw e
            fetchPages(variables, Captcha(getTurnstileToken("$baseUrl/", TURNSTILE_KEY), "turnstile1"))
        }

        return data.toPageList()
    }

    private suspend fun fetchPages(variables: PagesVariables, captcha: Captcha? = null): PageListData {
        val payload = graphQLBody(
            query = PAGES_QUERY,
            variables = variables,
            extensions = PagesExtensions(LANE, signQuery(PAGES_QUERY), captcha).toJsonElement(),
        )

        return decryptData(fetchGraphQL<EncryptedData>(payload).payload!!).parseAs()
    }

    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val quality = preferences.imageQuality

        if (quality == IMAGE_QUALITY_PREF_DEFAULT) return request

        return request.newBuilder()
            .url(
                IMAGE_PROXY.toHttpUrl().newBuilder()
                    .addPathSegment(request.url.host)
                    .addEncodedPathSegments(request.url.encodedPath.removePrefix("/"))
                    .addQueryParameter("w", quality)
                    .build(),
            )
            .build()
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = IMAGE_QUALITY_PREF
            title = "Image Quality"
            entries = arrayOf("Original", "Wp-800", "Wp-480")
            entryValues = arrayOf("original", "800", "480")
            setDefaultValue(IMAGE_QUALITY_PREF_DEFAULT)
            summary = "Warning: Wp quality servers can be slow and might not work sometimes"
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_ADULT_PREF
            title = "Show Adult Content"
            setDefaultValue(SHOW_ADULT_PREF_DEFAULT)
        }.also(screen::addPreference)
    }

    private suspend inline fun <reified T> fetchGraphQL(payload: RequestBody): T {
        repeat(MAX_RETRIES) {
            try {
                return client.post(apiUrl, apiHeaders, Fetch.XHR, payload).parseGraphQLAs<T>()
            } catch (e: GraphQLException) {
                val seconds = retryAfterRegex.find(e.message.orEmpty())?.groupValues?.get(1)?.toInt() ?: throw e
                delay(seconds.seconds)
            }
        }
        return client.post(apiUrl, apiHeaders, Fetch.XHR, payload).parseGraphQLAs<T>()
    }

    private val SharedPreferences.allowAdult
        get() = getBoolean(SHOW_ADULT_PREF, SHOW_ADULT_PREF_DEFAULT)

    private val SharedPreferences.imageQuality
        get() = getString(IMAGE_QUALITY_PREF, IMAGE_QUALITY_PREF_DEFAULT)!!
}

private val mangaPaths = setOf("manga", "read")
private const val LIMIT = 20
private const val MAX_RETRIES = 5
private const val TURNSTILE_KEY = "0x4AAAAAADXpHZ1lTeqKwhch"
private val retryAfterRegex = Regex("""again in (\d+)\s*second""")

// Parts of a title the site's search often fails on
private val unsearchableRegex = Regex("""(?:['’]s\b|['’"&\s])+""")

const val IMAGE_PROXY = "https://wp.youtube-anime.com"

private const val SHOW_ADULT_PREF = "pref_adult"
private const val SHOW_ADULT_PREF_DEFAULT = false
private const val IMAGE_QUALITY_PREF = "pref_quality"
private const val IMAGE_QUALITY_PREF_DEFAULT = "original"
