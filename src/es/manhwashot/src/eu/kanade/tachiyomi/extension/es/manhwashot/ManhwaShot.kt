package eu.kanade.tachiyomi.extension.es.manhwashot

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.decodeHex
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.xor
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document

@Source
abstract class ManhwaShot :
    KeiSource(),
    ConfigurableSource {
    override val altTitlesHeading = "Títulos alternativos"

    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::decryptPage)
    }

    private fun Document.getInitialData(): String = this.selectFirst("script#initial-data")!!.data()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val jsonData = client.get("$baseUrl/ranking/", Fetch.DOCUMENT).asJsoup().getInitialData()
        val mangas = jsonData.parseAs<RankingDto>().items.map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int) = getMangaList("$baseUrl/ultimas-actualizaciones/".toHttpUrl(), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val type = filters.firstInstanceOrNull<TypeFilter>()?.selected
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.checked
        val url = "$baseUrl/explorar/".toHttpUrl().newBuilder().apply {
            type?.let(::addPathSegment)
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            genres?.let { addQueryParameter("genero", it.joinToString(",")) }
            status?.let { addQueryParameter("estado", it) }
            // Without a type, text or filter, the catalogue only shows part of the series
            if (type == null && query.isBlank() && genres == null && status == null) addQueryParameter("ver", "todos")
        }.build()
        return getMangaList(url, page)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (!url.isSite()) return MangasPage(emptyList(), false)
        return when (url.pathSegments[0]) {
            "genero" -> getMangaList(url, page)
            // The novel tab lists text novels
            "explorar" -> if ("novela" in url.pathSegments) MangasPage(emptyList(), false) else getMangaList(url, page)
            else -> super.getMangasByUrl(url, page)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)
        if (!url.isSite() || url.pathSegments[0] != "manga" || slug.isNullOrEmpty()) return null
        val manga = SManga.create().apply { this.url = "/manga/$slug/" }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val jsonData = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().getInitialData()
        val result = jsonData.parseAs<MangaDetailsDto>()
        if (!fetchChapters) return SMangaUpdate(result.toSMangaDetails(), chapters)
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        return SMangaUpdate(result.toSMangaDetails(), result.getChapters(showLocked))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().getInitialData()
            .parseAs<ReaderDto>()
        if (!reader.allowed) return emptyList()
        return reader.toPages()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Mostrar capítulos bloqueados"
            summary = "Muestra con 🔒 los capítulos para usuarios registrados o VIP. Se abren tras iniciar sesión en WebView con una cuenta que pueda leerlos."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/explorar/", Fetch.DOCUMENT).asJsoup()
        .getInitialData()
        .parseAs<ExplorePageDto>()
        .genreList.mapNotNull {
            if (it.name == null || it.slug == null) {
                return@mapNotNull null
            }
            GenreDto(it.name, it.slug)
        }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            TypeFilter(),
            StatusFilter(),
            data?.let { GenreFilter(it.parseAs()) },
        ),
    )

    private suspend fun getMangaList(url: HttpUrl, page: Int): MangasPage {
        val pageUrl = baseUrl.toHttpUrl().newBuilder().apply {
            url.pathSegments.takeWhile { it != "page" }.filter { it.isNotEmpty() }.forEach(::addPathSegment)
            if (page > 1) addPathSegments("page/$page")
            addPathSegment("")
            encodedQuery(url.encodedQuery)
        }.build()
        val jsonData = client.get(pageUrl, Fetch.DOCUMENT).asJsoup().getInitialData()
        val result = jsonData.parseAs<LibraryDto>()
        val mangas = result.items.map { it.toSManga() }
        return MangasPage(mangas, result.hasNextPage())
    }

    private fun decryptPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        val hexKey = request.url.fragment
            ?.takeIf { it.isNotBlank() }
            ?: return response

        if (response.header("x-pg-enc") != "1") return response

        val key = runCatching { hexKey.decodeHex() }.getOrNull() ?: return response

        val body = response.body
        val decrypted = body.bytes().xor(key)

        return response.newBuilder()
            .body(decrypted.toResponseBody(body.contentType()))
            .build()
    }

    private fun HttpUrl.isSite() = host.removePrefix("www.") == baseUrl.toHttpUrl().host

    private companion object {
        const val PREF_SHOW_LOCKED = "pref_show_locked"
    }
}
