package eu.kanade.tachiyomi.extension.vi.mimihentai

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.minutes

@Source
abstract class MiMiHentai : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            if (response.code == 429 && response.request.url.host == baseUrl.toHttpUrl().host) {
                response.close()
                throw IOException("Bạn đang request quá nhanh!")
            }
            response
        }
        rateLimit(14, 1.minutes) { it.host == baseUrl.toHttpUrl().host }
        addInterceptor(::gatekeeperIntercept)
    }

    // Every page is replaced by a "Gatekeeper" Livewire form until the session has submitted
    // the password, which the page itself fills in after the video is clicked five times.
    private fun gatekeeperIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val gate = gatekeeperForm(response) ?: return response
        response.close()

        val component = gate.form.attr("wire:initial-data").parseAs<LivewireComponent>()
        val update = LivewireUpdate(
            fingerprint = component.fingerprint,
            serverMemo = component.serverMemo,
            updates = listOf(
                LivewireAction("syncInput", SyncInput("password", "password", gate.password).toJsonElement()),
                LivewireAction("callMethod", CallMethod("submit", "submit", emptyList()).toJsonElement()),
            ),
        )
        val submit = request.newBuilder()
            .url("$baseUrl/livewire/message/enter-secret")
            .post(update.toJsonRequestBody())
            .header("X-CSRF-TOKEN", gate.token)
            .header("X-Livewire", "true")
            .fetch(Fetch.XHR)
            .build()
        chain.proceed(submit).close()

        val retried = chain.proceed(request)
        if (gatekeeperForm(retried) != null) {
            retried.close()
            throw IOException("Không vượt qua được Gatekeeper, hãy mở WebView")
        }
        return retried
    }

    private class Gatekeeper(val form: Element, val password: String, val token: String)

    private fun gatekeeperForm(response: Response): Gatekeeper? {
        if (response.request.url.host != baseUrl.toHttpUrl().host) return null
        if (response.body.contentType()?.subtype != "html") return null
        val html = response.peekBody(64L * 1024).string()
        if (!html.contains("enter-secret")) return null
        val document = Jsoup.parse(html, baseUrl)
        val form = document.selectFirst("form[wire:initial-data*=enter-secret]") ?: return null
        val password = gatePasswordRegex.find(html)!!.groupValues[1]
        val token = livewireTokenRegex.find(html)!!.groupValues[1]
        return Gatekeeper(form, password, token)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList("$baseUrl/danh-sach?sort=-views&page=$page", page)

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("$baseUrl/danh-sach?page=$page", page)

    private suspend fun getMangaList(url: String, page: Int): MangasPage = mangaListParse(client.get(url, Fetch.DOCUMENT).asJsoup(), page)

    private fun mangaListParse(document: Document, page: Int): MangasPage {
        val mangaList = document.select("a.group").mapNotNull { element ->
            val href = element.absUrl("href")
            val title = element.selectFirst("h1")?.text()?.takeIf(String::isNotEmpty)
                ?: return@mapNotNull null
            SManga(
                url = href.toHttpUrlOrNull()?.encodedPath ?: href,
                title = title,
                thumbnailUrl = element.selectFirst("img")?.let(::imageUrl),
            )
        }
        val hasNextPage = document.selectFirst("a[href*='page=${page + 1}']") != null
        return MangasPage(mangaList, hasNextPage)
    }

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("keyword", query)
            addQueryParameter("page", page.toString())

            filters.forEach { filter ->
                when (filter) {
                    is GenreFilter -> {
                        val selectedGenres = filter.state.filter { it.state }.joinToString(",") { it.id }
                        if (selectedGenres.isNotEmpty()) {
                            addQueryParameter("filter[accept_genres]", selectedGenres)
                        }
                    }

                    is StatusFilter -> if (filter.state > 0) {
                        addQueryParameter("filter[status]", filter.toUriPart())
                    }

                    is SortFilter -> addQueryParameter("sort", filter.toUriPart())

                    else -> Unit
                }
            }
        }.build()

        return mangaListParse(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") {
            return null
        }

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val mangaUrl = "/truyen/$slug"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, mangaUrl).apply { initialized = true }
    }

    // =============================== Details ==============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val team = document.teamNames()
        return SMangaUpdate(
            manga = mangaDetailsParse(document, manga.url),
            chapters = chapterListParse(document, team),
        )
    }

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        val title = document.selectFirst("div.title p")!!.text()
        val bodyText = document.body().text()
        val genres = document.select("a[href*='/the-loai/']")
            .map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()
        val altTitles = document.selectFirst("div.title > div[title]")?.text()
            ?.split(" | ")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            ?.distinct()
            .orEmpty()

        return SManga(
            url = url,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = document.selectFirst("img.rounded.shadow-md.w-full")?.let(::imageUrl),
            author = document.selectFirst("a[href*='/tac-gia/']")?.text(),
            status = when {
                bodyText.contains("Đã hoàn thành") -> SManga.Status.COMPLETED
                bodyText.contains("Đang tiến hành") -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            stats = SManga.Stats(
                views = document.selectFirst("[style*=buttons] .abbreviation-number")
                    ?.let { it.attr("abbreviation").toLongOrNull() ?: it.text().parseCount() },
                followers = document.select("button")
                    .firstOrNull { it.attr("wire:click") == "toggleFavorite" }
                    ?.selectFirst("span.text-xl")
                    ?.text()
                    ?.parseCount(),
            ),
            description = document.selectFirst("[style*=synopsis] .md-md-container")?.toMarkdown(),
            extraInfo = listOfNotNull(
                document.teamNames().takeIf { it.isNotEmpty() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                document.linkedNames("nhan-vat").takeIf { it.isNotEmpty() }?.let { SManga.ExtraInfo("Nhân vật", it) },
                document.selectFirst("h1:containsOwn(Danh sách chapter)")?.nextElementSibling()?.text()
                    ?.takeIf { it.isNotEmpty() }
                    ?.substringBefore(' ')
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Số chương", it) },
            ),
        )
    }

    private fun Document.linkedNames(path: String): List<String> = select("div.title a[href*='/$path/']")
        .map { it.text() }
        .filter { it.isNotEmpty() }
        .distinct()

    private fun Document.teamNames(): List<String> = linkedNames("nhom-dich")

    // ============================== Chapters ==============================

    private fun chapterListParse(document: Document, scanlators: List<String>): List<SChapter> = document.select("div.chapter-list a").map { element ->
        val chapterName = element.selectFirst("h1")?.text()
            ?: element.attr("title").takeIf(String::isNotEmpty)
            ?: element.text()
        val href = element.absUrl("href")
        SChapter(
            url = href.toHttpUrlOrNull()?.encodedPath ?: href,
            name = chapterName,
            number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
            scanlators = scanlators,
            dateUpload = DATE_FORMAT.tryParseDateTime(element.parent()?.selectFirst("span.timeago")?.attr("datetime")),
            stats = SChapter.Stats(
                views = element.parent()?.parent()?.selectFirst(".abbreviation-number")
                    ?.let { it.attr("abbreviation").toLongOrNull() ?: it.text().parseCount() },
            ),
        )
    }

    private val chapterNumberRegex = Regex("""(?i)(?:chapter|chap|chương|chuong)\s*([0-9]+(?:\.[0-9]+)?)""")

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("img.lazy")
        .mapIndexed { index, element -> Page(index, imageUrl = imageUrl(element)) }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-kiem", Fetch.DOCUMENT).asJsoup()
        .select("label")
        .mapNotNull { element ->
            val id = genreIdRegex.matchEntire(element.attr("@click"))
                ?.groupValues
                ?.get(1)
                ?: return@mapNotNull null
            val name = element.text().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            GenreOption(name, id)
        }
        .distinctBy { it.id }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    // =============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val relatedList = document.select("h2")
            .firstOrNull { it.text() == "Có thể bạn thích" }
            ?.parent()
            ?.nextElementSibling()
            ?: return emptyList()

        return relatedList.select("li:not(.glide__slide--clone)").mapNotNull { card ->
            val link = card.selectFirst("a.group[href*=/truyen/]") ?: return@mapNotNull null
            val title = link.selectFirst("h1")?.text()?.takeIf(String::isNotEmpty)
                ?: return@mapNotNull null
            val href = link.absUrl("href")

            SManga(
                url = href.toHttpUrlOrNull()?.encodedPath ?: href,
                title = title,
                thumbnailUrl = link.selectFirst("img")?.let(::imageUrl),
            )
        }.distinctBy { it.url }
    }

    private fun imageUrl(element: Element): String = element.absUrl("data-src")
        .ifEmpty { element.absUrl("src") }

    private val gatePasswordRegex = Regex("""input\.value = '([^']+)'""")
    private val livewireTokenRegex = Regex("""livewire_token = '([^']+)'""")
    private val genreIdRegex = Regex("""toggleGenre\('([^']+)'\)""")

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
    }
}
