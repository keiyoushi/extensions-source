package eu.kanade.tachiyomi.extension.es.mangavault

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.array
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class MangaVault : KeiSource() {

    override val supportsFilterFetching = true

    // The site's only ranking is the home page's trending series of the week
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val section = document.selectFirst("h2:containsOwn(Popular esta semana)")!!.closest("section")!!
        val mangas = section.select("a[href^=/manga/]").map { card ->
            SManga.create().apply {
                setUrlWithoutDomain(card.absUrl("href"))
                title = card.selectFirst("h3")!!.text()
                thumbnailUrl = card.selectFirst("img")?.absUrl("src")
            }
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/api/mangas/search".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim().take(100))
            filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genres", it) }
            filters.firstInstanceOrNull<TypeFilter>()?.value?.let { addQueryParameter("type", it) }
            filters.firstInstanceOrNull<DemographicFilter>()?.value?.let { addQueryParameter("demographic", it) }
            filters.firstInstanceOrNull<StatusFilter>()?.value?.let { addQueryParameter("status", it) }
            addQueryParameter("nsfwMode", filters.firstInstanceOrNull<NsfwFilter>()?.value ?: "include")
            addQueryParameter("page", page.toString())
        }.build()
        solveShield()
        val result = client.get(url, Fetch.XHR.from("/explore")).parseAs<SearchResponse>()
        return MangasPage(result.results.map { it.toSManga() }, result.hasMore)
    }

    // The API answers 403 without the cookie the site's proof of work sets: a nonce whose SHA-256 with a counter
    // starts with `difficulty` zeros. The cookie lasts 2 hours, so the jar dropping it is when to solve again.
    private suspend fun solveShield() {
        if (client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).any { it.name == SHIELD_COOKIE }) return
        val shieldUrl = "$baseUrl/api/v1/shield"
        val challenge = client.get(shieldUrl, Fetch.XHR.from("/explore"), CacheControl.FORCE_NETWORK).parseAs<ShieldChallenge>()
        val prefix = "0".repeat(challenge.difficulty)
        val solution = generateSequence(0) { it + 1 }.first { "${challenge.nonce}:$it".sha256().toHexString().startsWith(prefix) }
        client.post(shieldUrl, Fetch.XHR.from("/explore"), challenge.solve(solution).toJsonRequestBody()).close()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host || segments.first() != "manga" || segments.size < 2) return null
        val manga = SManga.create().apply { this.url = "/manga/${segments[1]}" }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val mangaUrl = getMangaUrl(manga)
        val document = client.get(mangaUrl, Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url)) {
            if (!fetchChapters) return@SMangaUpdate chapters
            val token = document.island<SeriesChaptersProps>("chaptersToken").chaptersToken
            solveShield()
            val url = "$baseUrl/api/v1/series-chapters".toHttpUrl().newBuilder().addQueryParameter("t", token).build()
            client.get(url, Fetch.XHR.from(mangaUrl)).parseAs<ChapterListResponse>().chapters.map { it.toSChapter(manga.url) }
        }
    }

    private fun Document.toSManga(url: String) = SManga.create().apply {
        this.url = url
        title = selectFirst("main h1")!!.text()
        thumbnailUrl = selectFirst("main img[fetchpriority=high]")?.absUrl("src")
        val byline = selectFirst("main p:containsOwn(por)")
        author = byline?.selectFirst("span")?.text()
        // Type, status and demographic, then the genres
        val tags = selectFirst("main details")?.previousElementSibling()?.select("span")?.map { it.text() }.orEmpty()
        status = when {
            "En emisión" in tags -> SManga.Status.ONGOING
            "Finalizado" in tags -> SManga.Status.COMPLETED
            "Pausado" in tags -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        genres = tags.filterNot { it in STATUSES }
        description = MarkdownDescription.Builder()
            .description(selectFirst("main details > p"))
            .altTitles(byline?.nextElementSibling()?.text()?.split(" · ").orEmpty())
            .build()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val token = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().island<ReaderProps>("readerToken").readerToken
        solveShield()
        val url = "$baseUrl/api/v1/reader-pages".toHttpUrl().newBuilder().addQueryParameter("t", token).build()
        val response = client.get(url, Fetch.XHR.from(chapterUrl), ensureSuccess = false)
        if (response.code == 403) {
            val error = response.parseAs<ApiError>().error
            // Guests can read 3 chapters in total, counted with a cookie that lasts a year
            if (error == "registration_required") throw Exception("Límite de capítulos gratis alcanzado, inicia sesión en WebView")
            throw HttpException(403)
        }
        if (!response.isSuccessful) throw HttpException(response.code).also { response.close() }
        return response.parseAs<ReaderPages>().pages.mapIndexed { i, imageUrl -> Page(i, imageUrl = imageUrl) }
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/explore", Fetch.DOCUMENT).asJsoup().islandProps("genreOptions")

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<ExplorerProps>()?.genreOptions)

    private inline fun <reified T> Document.island(prop: String): T = islandProps(prop).parseAs<T>()

    // The server-side props of the Astro island that has this prop, in Astro's own encoding: [0, value] or [1, array]
    private fun Document.islandProps(prop: String): JsonElement = selectFirst("astro-island[props*='\"$prop\":']")!!.attr("props").parseAs<JsonElement>().fromAstro()

    private fun JsonElement.fromAstro(): JsonElement = when {
        this is JsonArray && size == 2 && this[0] is JsonPrimitive -> when (this[0].int) {
            1 -> JsonArray(this[1].array.map { it.fromAstro() })
            else -> this[1].fromAstro()
        }
        this is JsonObject -> JsonObject(mapValues { it.value.fromAstro() })
        else -> this
    }

    companion object {
        private const val SHIELD_COOKIE = "__mv_sh"
        private val STATUSES = setOf("En emisión", "Finalizado", "Pausado")
    }
}
