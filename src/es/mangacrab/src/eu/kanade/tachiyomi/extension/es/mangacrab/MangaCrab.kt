package eu.kanade.tachiyomi.extension.es.mangacrab

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.long
import keiyoushi.utils.parseAs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaCrab :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val apiUrl get() = "$baseUrl/api/mv"

    private val mvClientMutex = Mutex()

    @Volatile
    private var scannedMvClient: String? = null

    private suspend fun apiGet(url: HttpUrl): Response {
        val mvClient = preferences.getString(PREF_MV_CLIENT, null) ?: fetchMvClient(null)
        return try {
            client.get(url, apiHeaders(mvClient), Fetch.XHR)
        } catch (e: HttpException) {
            if (e.code != 403 || mvClient == scannedMvClient) throw e
            val freshMvClient = fetchMvClient(mvClient)
            if (freshMvClient == mvClient) throw e
            client.get(url, apiHeaders(freshMvClient), Fetch.XHR)
        }
    }

    private fun apiHeaders(mvClient: String): Headers = headersBuilder()
        .set(mvClient.substringBefore(':'), mvClient.substringAfter(':'))
        .build()

    private suspend fun fetchMvClient(stale: String?): String = mvClientMutex.withLock {
        preferences.getString(PREF_MV_CLIENT, null)?.takeIf { it != stale }?.let { return it }
        val mvClient = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            .select("link[rel=modulepreload]")
            .firstNotNullOfOrNull { chunk ->
                val script = client.get(chunk.absUrl("href"), Fetch.SCRIPT).body.string()
                MV_CLIENT_REGEX.find(script)?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }
            }
            ?: throw Exception("No se encontró el cliente de la API")
        scannedMvClient = mvClient
        preferences.edit().putString(PREF_MV_CLIENT, mvClient).apply()
        mvClient
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangas(page, feed = "discover")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangas(page, feed = "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()
        return getMangas(
            page = page,
            query = query,
            genres = genres?.included.orEmpty(),
            excludedGenres = genres?.excluded.orEmpty(),
            status = filters.firstInstanceOrNull<StatusFilter>()?.selected.orEmpty(),
            origin = filters.firstInstanceOrNull<OriginFilter>()?.selected.orEmpty(),
            ranking = filters.firstInstanceOrNull<RankingFilter>()?.selected.orEmpty(),
            feed = filters.firstInstanceOrNull<FeedFilter>()?.selected ?: "discover",
        )
    }

    private suspend fun getMangas(
        page: Int,
        query: String = "",
        genres: String = "",
        excludedGenres: String = "",
        status: String = "",
        origin: String = "",
        ranking: String = "",
        feed: String,
    ): MangasPage {
        val url = "$apiUrl/mangas".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", PER_PAGE.toString())
            .addQueryParameter("search", query)
            .apply {
                if (genres.isNotEmpty()) addQueryParameter("genres", genres)
                if (excludedGenres.isNotEmpty()) addQueryParameter("exclude_genres", excludedGenres)
            }
            .addQueryParameter("status", status)
            .addQueryParameter("origin", origin)
            .addQueryParameter("chapter_type", "")
            .addQueryParameter("ranking", ranking)
            .addQueryParameter("feed", feed)
            .addQueryParameter("nsfw", "false")
            .addQueryParameter("nsfw_only", "false")
            .build()

        val dto = apiGet(url).parseAs<MangasDto>()
        return MangasPage(dto.items.map { it.toSManga() }, dto.pagination.hasNext)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain()) return null
        if (url.pathSegments.getOrNull(0) != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaDto(slug).toSManga().apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = getMangaUrl(manga).toHttpUrl().pathSegments[1]
        val savedId = manga.memo["mangaId"]?.long
        val details = if (savedId == null) getMangaDto(slug) else null
        val mangaId = savedId ?: details!!.id
        return SMangaUpdate(
            manga = {
                when {
                    details != null -> details.toSManga()
                    fetchDetails -> getMangaDto(slug).toSManga()
                    else -> manga
                }
            },
            chapters = { if (fetchChapters) getChapters(mangaId) else chapters },
        )
    }

    private suspend fun getMangaDto(slug: String): MangaDto = apiGet("$apiUrl/mangas/by-slug/$slug".toHttpUrl()).parseAs()

    private suspend fun getChapters(mangaId: Long): List<SChapter> {
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        val url = "$apiUrl/mangas/$mangaId/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", CHAPTERS_PER_PAGE.toString())
            .build()
        return apiGet(url)
            .parseAs<ChaptersDto>()
            .items
            .filter { showLocked || !it.isLocked }
            .map { it.toSChapter(mangaId) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val mangaId = chapter.memo["mangaId"]?.long
            ?: throw Exception("Actualiza la lista de capítulos")

        val url = "$apiUrl/mangas/$mangaId/chapter".toHttpUrl().newBuilder()
            .addQueryParameter("chapter_slug", getChapterUrl(chapter).toHttpUrl().pathSegments.last())
            .build()
        val dto = apiGet(url).parseAs<ChapterContentDto>()

        if (dto.isLocked) {
            throw Exception(
                if (dto.scheduleTs == 0L) {
                    "Capítulo VIP bloqueado"
                } else {
                    "Capítulo VIP bloqueado hasta el ${Instant.ofEpochSecond(dto.scheduleTs).atZone(ZoneId.systemDefault()).format(UNLOCK_FORMAT)}"
                },
            )
        }

        val securityHeader = dto.security?.takeIf { it.enabled == 1 }?.header
        val content = dto.content ?: return emptyList()
        if (!content.text.isNullOrEmpty()) throw Exception("Los capítulos de novela no son compatibles")
        return (content.pages + content.images).mapIndexed { index, imageUrl ->
            Page(index, imageUrl = if (securityHeader == null) imageUrl else "$imageUrl#$securityHeader")
        }
    }

    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val securityHeader = request.url.fragment ?: return request
        return request.newBuilder().header("fansy", securityHeader).build()
    }

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement = apiGet("$apiUrl/mangas/filters".toHttpUrl()).parseAs<JsonElement>()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = data?.parseAs<FiltersDto>() ?: return FilterList()
        return FilterList(
            FeedFilter(filters.feeds),
            RankingFilter(filters.rankings),
            StatusFilter(filters.statuses),
            OriginFilter(filters.origins),
            GenreFilter(filters.genres),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Mostrar capítulos bloqueados"
            summary = "Muestra con 🔒 los capítulos VIP de acceso anticipado."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private companion object {
        const val PER_PAGE = 24
        const val CHAPTERS_PER_PAGE = 5000
        const val PREF_MV_CLIENT = "pref_mv_header"
        val MV_CLIENT_REGEX = Regex("""return\s*\{\s*["'`]([A-Za-z0-9-]+)["'`]\s*:\s*[`"']([A-Za-z0-9_-]+)[`"']\s*\}\s*\}\s*function""")
        const val PREF_SHOW_LOCKED = "pref_show_locked"
        val UNLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT)
    }
}
