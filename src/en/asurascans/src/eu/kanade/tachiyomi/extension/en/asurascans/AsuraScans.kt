package eu.kanade.tachiyomi.extension.en.asurascans

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getLocalStorage
import keiyoushi.utils.getPreferences
import keiyoushi.utils.intOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.IOException
import org.jsoup.nodes.Document
import kotlin.io.use
import kotlin.time.Duration.Companion.seconds

@Source
abstract class AsuraScans :
    KeiSource(),
    ConfigurableSource {
    private val apiUrl = "https://api.asurascans.com/api"

    private val preferences: SharedPreferences = getPreferences {
        if (contains("pref_url_map")) {
            edit().remove("pref_url_map").apply()
        }
        if (contains("pref_base_url_host")) {
            edit().remove("pref_base_url_host").apply()
        }
        if (contains("pref_permanent_manga_url_2_en")) {
            edit().remove("pref_permanent_manga_url_2_en").apply()
        }
        if (contains("pref_slug_map")) {
            edit().remove("pref_slug_map").apply()
        }
        if (contains("pref_dynamic_url")) {
            edit().remove("pref_dynamic_url").apply()
        }
        if (contains("pref_slug_map_2")) {
            edit().remove("pref_slug_map_2").apply()
        }
        if (contains("pref_force_high_quality")) {
            edit().remove("pref_force_high_quality").apply()
        }
    }

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::scrambledImageInterceptor)
        rateLimit(2, 2.seconds) { !it.encodedPath.contains("/covers/") }
    }

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(defaultSort = "popular")))

    override suspend fun getLatestUpdates(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(defaultSort = "latest")))

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/series".toHttpUrl().newBuilder().apply {
            addQueryParameter("offset", ((page - 1) * PER_PAGE_LIMIT).toString())
            addQueryParameter("limit", PER_PAGE_LIMIT.toString())
            if (query.isNotBlank()) {
                addQueryParameter("search", query)
            }

            filters.filterIsInstance<UriFilter>().forEach {
                it.addToUri(this)
            }
        }.build()

        client.get(url, Fetch.XHR).use { response ->
            val result = response.parseAs<DataDto<List<MangaDto>>>()
            val mangas = result.data.orEmpty().map { it.toSManga(baseUrl) }
            return MangasPage(mangas, result.meta!!.hasMore)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host == baseUrl.toHttpUrl().host && url.pathSegments[0] == "comics") {
            val slug = url.pathSegments[1]

            val tmpManga = SManga.create().apply {
                this.url = "/series/$slug"
                memo = buildJsonObject { put("slug", slug) }
            }

            return getMangaUpdate(tmpManga, emptyList(), fetchDetails = true, fetchChapters = false).manga
        }

        return null
    }

    // ============================== Details ==============================

    override fun getMangaUrl(manga: SManga): String {
        val randomSlug = manga.memo["slug"]?.string
            ?: run {
                val oldSlugMap = preferences.getString(SLUG_MAP, "{}")!!.parseAs<JsonObject>()
                val slug = getMangaSlug(manga.url)

                oldSlugMap[slug]?.string ?: slug
            }

        return "$baseUrl/comics/$randomSlug"
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = getMangaUrl(manga)
        var response = client.get(url, Fetch.DOCUMENT, ensureSuccess = false)

        // retry without random suffix, it redirects to new random suffix
        if (!response.isSuccessful) {
            response.close()
            response = client.get(url.replace(URL_RANDOM_PART, ""), Fetch.DOCUMENT)
        }

        response.use { response ->
            val document = response.asJsoup()

            val manga = document.extractAstroProp<MangaDetailsDto>("title", "description")
                .toSMangaDetails()
            document.extractAstroProp<MangaUrlDto>("publicUrl")
                .apply(manga, baseUrl)
            val randomMangaSlug = manga.memo["slug"]!!.string

            val hidePremium = preferences.hidePremiumChapters()
            val chapters = document.extractAstroProp<ChapterListDto>("chapters").chapters
                ?.filterNot { hidePremium && it.isLocked }
                .orEmpty()
                .map { it.toSChapter(randomMangaSlug) }

            return SMangaUpdate(manga, chapters)
        }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        client.get(getMangaUrl(manga), Fetch.DOCUMENT).use { response ->
            val document = response.asJsoup()

            return document.select("h2:contains(recommended) + div a[href*=/comics/]").mapNotNull { el ->
                val slug = el.absUrl("href")
                    .toHttpUrlOrNull()
                    ?.pathSegments
                    ?.getOrNull(1)
                    ?: return@mapNotNull null

                SManga.create().apply {
                    url = "/series/${slug.replace(URL_RANDOM_PART, "")}"
                    memo = buildJsonObject {
                        put("slug", slug)
                    }
                    title = el.selectFirst(".mt-2 span")?.ownText() ?: return@mapNotNull null
                    thumbnail_url = el.selectFirst("img")?.absUrl("src")
                }
            }
        }
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val randomSlug = chapter.memo["mangaSlug"]?.string
            ?: throw Exception("Refresh Chapter List")
        val number = chapter.url.substringAfter("/chapter/")

        return "$baseUrl/comics/$randomSlug/chapter/$number"
    }

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = getChapterUrl(chapter)

        client.get(url, Fetch.DOCUMENT).use { response ->
            val document = response.asJsoup()
            var pages = try {
                document.extractAstroProp<PageListDto>("pages").pages
            } catch (_: Exception) {
                emptyList()
            }

            if (pages.isEmpty()) {
                val mangaSlug = response.request.url.pathSegments[1]
                val number = response.request.url.pathSegments[3]
                pages = fetchPremiumPages(mangaSlug, number)
            }

            return pages.mapIndexed { index, pageDto ->
                val url = if (!pageDto.tiles.isNullOrEmpty()) {
                    val data = PageData(
                        pageDto.tiles,
                        pageDto.tileCols ?: 4,
                        pageDto.tileRows ?: 5,
                    )
                    pageDto.url.toHttpUrl().newBuilder()
                        .fragment(data.toJsonString())
                        .toString()
                } else {
                    pageDto.url
                }

                Page(index, imageUrl = url)
            }
        }
    }

    private suspend fun fetchPremiumPages(mangaSlug: String, number: String): List<PageDto> {
        // The site's reader sends the access_token it keeps in WebView localStorage
        // as a Bearer token; the cookie of the same name is only a fallback copy.
        val accessToken = getWebViewToken("access_token") ?: cookieToken("access_token")
            ?: return emptyList()

        val pages = fetchPremiumPages(mangaSlug, number, accessToken)
        if (pages.isNotEmpty()) return pages

        // An expired access token is treated as anonymous by the API and returns
        // no pages, so refresh it once like the site's reader does before retrying.
        val refreshToken = getWebViewToken("refresh_token") ?: cookieToken("refresh_token")
            ?: return emptyList()
        val refreshed = refreshAccessToken(refreshToken) ?: return emptyList()
        saveTokensToWebView(refreshed.first, refreshed.second)

        return if (refreshed.first != accessToken) {
            fetchPremiumPages(mangaSlug, number, refreshed.first)
        } else {
            emptyList()
        }
    }

    private suspend fun fetchPremiumPages(mangaSlug: String, number: String, accessToken: String): List<PageDto> {
        val headers = headersBuilder()
            .set("Authorization", "Bearer $accessToken")
            .build()

        return try {
            client.get("$apiUrl/series/$mangaSlug/chapters/$number", headers, Fetch.XHR).use { response ->
                response.parseAs<PremiumPageListDto>().data.chapter.pages
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun refreshAccessToken(refreshToken: String): Pair<String, String?>? = try {
        client.post(
            url = "$apiUrl/auth/refresh",
            fetch = Fetch.XHR,
            body = RefreshRequestDto(refreshToken).toJsonRequestBody(),
        ).use { response ->
            response.parseAs<RefreshTokenDto>().data.let { it.accessToken to it.refreshToken }
        }
    } catch (_: Exception) {
        null
    }

    private suspend fun getWebViewToken(key: String): String? = try {
        getLocalStorage(baseUrl, key)?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    private fun cookieToken(name: String): String? = client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
        .find { it.name == name }?.value?.takeIf { it.isNotBlank() }

    // Keep the WebView session in sync when the API rotates the refresh token.
    private suspend fun saveTokensToWebView(accessToken: String, refreshToken: String?) {
        val script = buildString {
            append("localStorage.setItem('access_token', ${accessToken.toJsonString()});")
            append("document.cookie = 'access_token=' + localStorage.getItem('access_token') + ';path=/;max-age=86400';")
            if (refreshToken != null) {
                append("localStorage.setItem('refresh_token', ${refreshToken.toJsonString()});")
                append("document.cookie = 'refresh_token=' + localStorage.getItem('refresh_token') + ';path=/;max-age=2592000';")
            }
        }

        try {
            runWebView(timeout = 10.seconds) {
                onPageFinished { evaluateJs(script) { resolve(Unit) } }
                loadData(baseUrl, """<link rel="icon" href="data:,">""")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best effort: the refreshed token already served this request.
        }
    }

    // ============================== Filters ==============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val genres = async {
            client.get("$baseUrl/browse", Fetch.DOCUMENT)
                .extractAstroProp<AvailableGenres>("availableGenres")
                .availableGenres
        }

        val creators = async {
            client.get("$apiUrl/creators", Fetch.XHR).parseAs<DataDto<Creators>>().data!!
        }

        FiltersDto(
            genres = genres.await(),
            authors = creators.await().authors,
            artists = creators.await().artists,
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
        )

        data?.also {
            val dto = it.parseAs<FiltersDto>()

            filters.add(GenresFilter(dto.genres))
            filters.add(CreatorFilter(dto.authors, dto.artists))
        }

        filters.add(MinChaptersFilter())

        return FilterList(filters)
    }

    // ============================= Utilities =============================

    private fun getMangaSlug(url: String): String = when {
        url.contains("/series/") -> url.substringAfter("/series/").substringBefore("/")
        url.contains("/comics/") -> url.substringAfter("/comics/").substringBefore("/")
        url.contains("/manga/") -> OLD_FORMAT_MANGA_REGEX.find(url)?.groupValues?.get(2) ?: url.substringAfter("/manga/").substringBefore("/")
        else -> url.trim('/')
    }

    private fun scrambledImageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment
            ?: return response
        if (!fragment.startsWith("{")) return response

        val pageData = fragment.parseAs<PageData>()
        val source = response.use {
            BitmapFactory.decodeStream(it.body.byteStream())
        } ?: throw IOException("Failed to decode image")

        val tileW = source.width / pageData.tileCols
        val tileH = source.height / pageData.tileRows

        val output = Bitmap.createBitmap(
            tileW * pageData.tileCols,
            tileH * pageData.tileRows,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(output)

        for (w in pageData.tiles.indices) {
            val j = pageData.tiles[w]

            val srcCol = w % pageData.tileCols
            val srcRow = w / pageData.tileCols
            val dstCol = j % pageData.tileCols
            val dstRow = j / pageData.tileCols

            val srcRect = Rect(srcCol * tileW, srcRow * tileH, (srcCol + 1) * tileW, (srcRow + 1) * tileH)
            val dstRect = Rect(dstCol * tileW, dstRow * tileH, (dstCol + 1) * tileW, (dstRow + 1) * tileH)

            canvas.drawBitmap(source, srcRect, dstRect, null)
        }

        val buffer = Buffer().apply {
            output.compress(Bitmap.CompressFormat.WEBP, 100, outputStream())
        }

        source.recycle()
        output.recycle()

        return response.newBuilder()
            .body(buffer.asResponseBody("image/webp".toMediaType()))
            .build()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_PREMIUM_CHAPTERS
            title = "Hide premium chapters"
            summary = "Hides the chapters that require a subscription to view"
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    private fun SharedPreferences.hidePremiumChapters(): Boolean = getBoolean(
        PREF_HIDE_PREMIUM_CHAPTERS,
        true,
    )

    private inline fun <reified T> Document.extractAstroProp(vararg key: String): T {
        val selector = key.joinToString(separator = "") { "[props*=$it]" }
        val prop = selectFirst(selector)?.attr("props")
            ?: throw Exception("Unable to find prop with ${key.contentToString()}")
        val json = prop.parseAs<JsonElement>()
        val unwrapped = json.unwrapAstro()

        return unwrapped.parseAs()
    }

    private inline fun <reified T> Response.extractAstroProp(key: String): T = asJsoup().extractAstroProp(key)

    private fun JsonElement.unwrapAstro(): JsonElement = when (this) {
        is JsonArray -> when {
            isEmpty() -> JsonNull
            size == 1 && (this[0] as? JsonPrimitive)?.intOrNull != null ->
                JsonNull
            size == 2 && (this[0] as? JsonPrimitive)?.intOrNull != null ->
                this[1].unwrapAstro()
            else -> JsonArray(map { it.unwrapAstro() })
        }
        is JsonObject -> JsonObject(mapValues { it.value.unwrapAstro() })
        else -> this
    }
}

private const val PER_PAGE_LIMIT = 20
private val OLD_FORMAT_MANGA_REGEX = """^/manga/(\d+-)?([^/]+)/?$""".toRegex()
private const val PREF_HIDE_PREMIUM_CHAPTERS = "pref_hide_premium_chapters"
private const val SLUG_MAP = "slug_map_v2"
private val URL_RANDOM_PART = Regex("""-[a-z0-9]{8}$""")
