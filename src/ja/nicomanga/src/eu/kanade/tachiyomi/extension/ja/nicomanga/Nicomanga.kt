package eu.kanade.tachiyomi.extension.ja.nicomanga

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class Nicomanga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(2)
    }

    // ============================== Popular ==============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaListPage(
        "$baseUrl/manga-list.html".toHttpUrl().newBuilder()
            .addQueryParameter("p", page.toString())
            .addQueryParameter("pr", "popular")
            .build(),
    )

    // ============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaListPage(
        "$baseUrl/manga-list.html".toHttpUrl().newBuilder()
            .addQueryParameter("p", page.toString())
            .addQueryParameter("pr", "new")
            .build(),
    )

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val author = filters.firstInstanceOrNull<AuthorFilter>()?.state?.trim()

        // The site splits name (n) and author (a) search into separate parameters
        // (ANDing them yields "No Manga Found"), and the global search only fills
        // the plain query - so when the name search comes back empty, retry the
        // query as an author search.
        if (query.isNotBlank() && author.isNullOrBlank() && page == 1) {
            val byName = searchPage(page, query, null, filters)
            if (byName.mangas.isNotEmpty()) return byName

            val byAuthor = searchPage(page, null, query, filters)
            if (byAuthor.mangas.isNotEmpty()) return byAuthor

            return byName
        }

        return searchPage(page, query, author, filters)
    }

    private suspend fun searchPage(page: Int, name: String?, author: String?, filters: FilterList): MangasPage {
        val url = "$baseUrl/manga-list.html".toHttpUrl().newBuilder()
            .addQueryParameter("p", page.toString())

        if (!name.isNullOrBlank()) {
            url.addQueryParameter("n", name.trim())
        }

        if (!author.isNullOrBlank()) {
            url.addQueryParameter("a", author.trim())
        }

        filters.firstInstanceOrNull<SortFilter>()?.state?.let { state ->
            val sortables = arrayOf("last_update", "views", "post", "name")
            val prs = arrayOf("all", "popular", "new", "az")

            url.addQueryParameter("s", sortables[state.index])
            url.addQueryParameter("pr", prs[state.index])
            url.addQueryParameter("st", if (state.ascending) "ASC" else "DESC")
        }

        val genres = filters.firstInstanceOrNull<GenreList>()?.state
            ?.filter { it.state }
            ?.map { it.id }
            ?: emptyList()

        if (genres.isNotEmpty()) {
            url.addQueryParameter("g", genres.joinToString(","))
            val logicFilter = filters.firstInstanceOrNull<MatchingLogic>()
            url.addQueryParameter("gm", (logicFilter?.state ?: 1).toString())
        }

        return fetchMangaListPage(url.build())
    }

    // ========================== Details & chapters ========================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val payload = fetchChaoticPayload(getMangaUrl(manga).toHttpUrl())
        val details = payload.manga!!.toSManga(baseUrl)
        val chapterList = payload.chaptersList.orEmpty().map { it.toSChapter() }

        return SMangaUpdate(details, chapterList)
    }

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val images = fetchChaoticPayload(getChapterUrl(chapter).toHttpUrl()).images.orEmpty()

        return images.mapIndexed { i, url ->
            Page(i, imageUrl = url)
        }
    }

    // ============================= Utilities =============================

    private suspend fun fetchMangaListPage(url: HttpUrl): MangasPage {
        val response = fetchListResponse(url)
        val mangas = parseListItems(response.items).map { it.toSManga(baseUrl) }

        return MangasPage(mangas, response.pagination?.hasNextPage == true)
    }

    private suspend fun fetchListResponse(url: HttpUrl): ListResponse = fetchPageData(url) {
        it is JsonObject && "pagination" in it && "items" in it
    }

    private fun parseListItems(items: JsonElement?): List<NListManga> = when (items) {
        is JsonPrimitive -> {
            if (items.isString && items.content.isNotEmpty()) {
                decodeXorStream(items.content, LIST_PAYLOAD_KEY).parseAs()
            } else {
                emptyList()
            }
        }
        is JsonArray -> items.parseAs()
        else -> emptyList()
    }

    private suspend fun fetchChaoticPayload(url: HttpUrl): Payload {
        val response = fetchPageData<Payload>(url) {
            it is JsonObject && "chaotic_payload" in it
        }
        return response.chaoticPayload
            ?.takeIf { it.isNotEmpty() }
            ?.let { decodeXorStream(it, DETAIL_PAYLOAD_KEY).parseAs<Payload>() }
            ?: response
    }

    private suspend inline fun <reified T> fetchPageData(
        url: HttpUrl,
        noinline predicate: (JsonElement) -> Boolean,
    ): T {
        // The site toggles between inline Next.js flight data (_deferred: false) and a deferred
        // /ad-frame/data?k=<payloadKey> endpoint (_deferred: true).
        val data = client.get(url, Fetch.DOCUMENT).extractNextJs<JsonObject> {
            it is JsonObject && (!it["payloadKey"]?.stringOrNull.isNullOrEmpty() || predicate(it))
        } ?: throw Exception("Page data not found")

        val payloadKey = data["payloadKey"]?.stringOrNull?.takeIf { it.isNotEmpty() }
        if (payloadKey != null) {
            val dataUrl = "$baseUrl/ad-frame/data".toHttpUrl().newBuilder()
                .addQueryParameter("k", payloadKey)
                .build()

            return client.get(dataUrl, Fetch.XHR.from(url)).parseAs()
        }

        return data.parseAs()
    }

    /**
     * Deferred list items and detail/chapter chaotic payloads are XOR-obfuscated byte-by-byte,
     * with each byte shifted by 19968 into CJK Unified Ideographs.
     */
    private fun decodeXorStream(encoded: String, key: String): String {
        val bytes = ByteArray(encoded.length)
        for (i in encoded.indices) {
            bytes[i] = (((encoded.codePointAt(i) - 19968) xor key[i % key.length].code) and 0xFF).toByte()
        }
        return bytes.decodeToString()
    }

    // ============================== Filters ==============================

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val response = fetchListResponse("$baseUrl/manga-list.html".toHttpUrl())
        return GenresPayload(response.genresList).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<GenresPayload>()
            ?.genres
            ?.map { Genre(it.name, it.id) }
            .orEmpty()

        return FilterList(
            AuthorFilter(),
            SortFilter(),
            MatchingLogic(),
            Filter.Separator(),
            GenreList(genres),
        )
    }

    // ============================= Companion =============================

    private companion object {
        const val LIST_PAYLOAD_KEY = "NicoManga"
        const val DETAIL_PAYLOAD_KEY = "NicoMangaX2"
    }
}
