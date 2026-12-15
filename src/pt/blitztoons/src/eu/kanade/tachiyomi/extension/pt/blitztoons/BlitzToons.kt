package eu.kanade.tachiyomi.extension.pt.blitztoons

import android.util.Base64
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl.Companion.FORCE_NETWORK
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

@Source
abstract class BlitzToons : KeiSource() {

    override val supportsFilterFetching = true

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(catalogUrl("populares", page))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(catalogUrl("recentes", page))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/obras".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<QueryFilter>().forEach { filter ->
                filter.value?.let { addQueryParameter(filter.param, it) }
            }
            addQueryParameter("p", page.toString())
        }.build()
        return getMangaList(url)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (!url.isSiteUrl() || url.pathSegments != listOf("obras")) return super.getMangasByUrl(url, page)
        val listUrl = "$baseUrl/obras".toHttpUrl().newBuilder()
            .encodedQuery(url.encodedQuery)
            .setQueryParameter("p", page.toString())
            .build()
        return getMangaList(listUrl)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (!url.isSiteUrl() || segments.size < 2 || segments[0] !in setOf("obra", "ler") || segments[1].isEmpty()) return null
        val mangaUrl = "/obra/${segments[1]}"
        return client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup().toSManga(mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT, cacheControl = FORCE_NETWORK).let { response ->
            if (response.header("x-cache-status") !in STALE_CACHE_STATUSES) return@let response
            response.close()
            client.get(chapterUrl, Fetch.DOCUMENT, cacheControl = FORCE_NETWORK)
        }.asJsoup()
        val pageToken = document.selectFirst("[data-block][data-pt]")!!.attr("data-pt")
        val key = readerKey(document.selectFirst("script[src*=/reader.js]")!!.absUrl("src"), chapterUrl)
        val url = "$baseUrl/api/paginas".toHttpUrl().newBuilder().apply {
            chapterUrl.toHttpUrl().pathSegments.drop(1).forEach(::addPathSegment)
            addQueryParameter("t", pageToken)
        }.build()
        val signature = Base64.encodeToString("p|$pageToken".hmacSha256(key), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val apiHeaders = headersBuilder()
            .set("Accept", "application/json")
            .set("X-BT-P", signature)
            .build()
        return client.get(url, apiHeaders, Fetch.XHR.from(chapterUrl)).parseAs<PagesDto>().paginas
            .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/obras", Fetch.DOCUMENT).asJsoup()
        .select(".filter-gen a.chip[href*=genero=]")
        .map { it.text() to it.absUrl("href").toHttpUrl().queryParameter("genero")!! }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<Pair<String, String>>>())

    private fun catalogUrl(order: String, page: Int) = "$baseUrl/obras".toHttpUrl().newBuilder()
        .addQueryParameter("ordem", order)
        .addQueryParameter("p", page.toString())
        .build()

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.card").map { it.toSManga() }
        return MangasPage(mangas, document.selectFirst("nav.pager a:containsOwn(Próxima)") != null)
    }

    private fun Element.toSManga(): SManga {
        val link = selectFirst(".card-title a")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            title = link.text(),
            thumbnailUrl = selectFirst(".card-cover img")?.absUrl("src"),
        )
    }

    private fun Document.toSManga(mangaUrl: String): SManga {
        val rating = selectFirst(".sstat:has(span:containsOwn(notas))")
        return SManga(
            url = mangaUrl,
            title = selectFirst(".sbanner-txt h1")!!.text(),
            thumbnailUrl = selectFirst("img.sbanner-cover")?.absUrl("src"),
            genres = select(".sgenres span").mapNotNull { it.textOrNull() }.distinct(),
            status = when (selectFirst(".smeta div:has(dt:containsOwn(Status)) dd")?.text()?.lowercase()) {
                "em lançamento" -> SManga.Status.ONGOING
                "completo" -> SManga.Status.COMPLETED
                "hiato" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .rating(
                    rating?.selectFirst("strong")?.text()?.removePrefix("★")?.trim()?.toDoubleOrNull(),
                    votes = rating?.selectFirst("span")?.text()?.substringBefore(" ")?.toIntOrNull(),
                )
                .info(selectFirst(".sbanner-txt .pill")?.text())
                .description(selectFirst(".syn"), keepNewlines = true)
                .altTitles(listOfNotNull(selectFirst(".sbanner-txt .salt")?.textOrNull()))
                .build(),
        )
    }

    private fun Document.toSChapters(): List<SChapter> = select("ul.chaplist li.chap").map { item ->
        val link = item.selectFirst("a.chap-alvo")!!
        SChapter(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            name = link.selectFirst(".chap-nome")!!.text(),
            chapterNumber = item.attr("data-num").toFloatOrNull() ?: -1f,
            dateUpload = Instant.tryParse(item.selectFirst("time[datetime]")?.attr("datetime")),
        )
    }

    private val readerKeys = ConcurrentHashMap<String, ByteArray>()

    private suspend fun readerKey(scriptUrl: String, chapterUrl: String): ByteArray = readerKeys.getOrPut(scriptUrl) {
        val script = client.get(scriptUrl, Fetch.SCRIPT.from(chapterUrl)).body.string()
        HMAC_KEY_REGEX.find(script)!!.groupValues[1]
            .replace(KEY_CLEANUP_REGEX, "")
            .encodeToByteArray()
    }

    private fun HttpUrl.isSiteUrl() = host.removePrefix("www.") == baseUrl.toHttpUrl().host

    companion object {
        private val STALE_CACHE_STATUSES = setOf("STALE", "UPDATING")

        // ["...", "...", ...].join("")
        private val HMAC_KEY_REGEX = Regex("""\[((?:"[^"]+"\s*,?\s*)+)]\.join\(["']{2}\)""")
        private val KEY_CLEANUP_REGEX = Regex("""["\s,]""")
    }
}

@Serializable
class PagesDto(val paginas: List<String>)
