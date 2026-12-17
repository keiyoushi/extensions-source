package eu.kanade.tachiyomi.extension.pt.roxinha

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.getLocalStorage
import keiyoushi.utils.parseAs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer

@Source
abstract class Roxinha : KeiSource() {
    override val altTitlesHeading = "Títulos alternativos"

    private val apiUrl = "$baseUrl/api"

    private var token: String? = null

    private val tokenMutex = Mutex()

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.LATEST)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga") return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        return fetchManga(id.toString()).toSManga(baseUrl).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val offset = (page - 1) * 24
        val url = "$apiUrl/manga/search/advanced".toHttpUrl().newBuilder().apply {
            addQueryParameter("limit", "24")
            addQueryParameter("offset", offset.toString())
            addQueryParameter("mode", "default")

            if (query.isNotBlank()) {
                addQueryParameter("q", query)
            }

            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> {
                        addQueryParameter("sort", filter.selected)
                        addQueryParameter("order", filter.order)
                    }
                    is StatusFilter -> addQueryParameter("status", filter.selected)
                    is TypeFilter -> addQueryParameter("type", filter.selected)
                    else -> {}
                }
            }
        }.build()

        val dto = client.get(url, Fetch.XHR).parseAs<SearchResponseDto>()
        return MangasPage(dto.mangas.map { it.toSManga(baseUrl) }, dto.hasMore)
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override val supportRelatedMangasBySearch = true

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val dto = fetchManga(manga.url)
        return SMangaUpdate(dto.toSManga(baseUrl), dto.toSChapters())
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/reader/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = "$apiUrl/manga/chapter/${chapter.url}"
        val fetch = Fetch.XHR.from(getChapterUrl(chapter))
        val accessHeaders = chapterHeaders(chapterUrl, fetch)
        return client.get(chapterUrl, accessHeaders, fetch).parseAs<ChapterDetailsDto>().toPages(baseUrl)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
    )

    private suspend fun fetchManga(id: String) = client.get("$apiUrl/manga/$id", Fetch.XHR).parseAs<MangaDto>()

    private suspend fun chapterHeaders(chapterUrl: String, fetch: Fetch): Headers = tokenMutex.withLock {
        val cached = token
        if (cached != null) {
            access(chapterUrl, fetch, cached)?.let { return it }
        }
        val session = getLocalStorage(baseUrl, "token")?.takeIf { it != cached } ?: throw Exception(LOGIN_MESSAGE)
        token = session
        access(chapterUrl, fetch, session) ?: throw Exception(LOGIN_MESSAGE)
    }

    // Null when the site refuses the session, as the site's client decides it
    private suspend fun access(chapterUrl: String, fetch: Fetch, token: String): Headers? {
        val builder = authHeaders(token)
        val response = client.get("$chapterUrl/access", builder.build(), fetch, ensureSuccess = false)
        if (response.isSuccessful) {
            return builder.set("X-Chapter-Access", response.parseAs<TicketDto>().ticket).build()
        }
        val error = response.use { if (it.body.contentType()?.subtype == "json") it.parseAs<ErrorDto>().error else null }
        return when {
            response.code == 401 -> null
            response.code == 403 && error != null && isSessionError(error) -> null
            error != null -> throw Exception(error)
            else -> throw HttpException(response.code)
        }
    }

    private fun isSessionError(error: String): Boolean {
        val normalized = Normalizer.normalize(error, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase()
        return SESSION_ERRORS.any { it in normalized }
    }

    private fun authHeaders(token: String) = headersBuilder().set("Authorization", "Bearer $token")

    companion object {
        private const val LOGIN_MESSAGE = "Faça login na WebView para ler os capítulos"
        private val DIACRITICS = Regex("""\p{Mn}+""")
        private val SESSION_ERRORS = listOf("token nao fornecido", "token invalido ou expirado", "usuario inativo ou nao encontrado")
    }
}
