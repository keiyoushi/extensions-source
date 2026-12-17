package eu.kanade.tachiyomi.extension.vi.cuutruyenmoe

import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class CuuTruyenMoe :
    KeiSource(),
    ConfigurableSource {
    override val altTitlesHeading = "Tên khác"

    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = rateLimit(5)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PASSWORD_PREF
            title = "Mật khẩu truy cập website"
            summary = "Mặc định: $DEFAULT_PASSWORD"
            setDefaultValue(DEFAULT_PASSWORD)
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(getDocument(listingUrl("-views", page)), page)

    private fun listingUrl(sort: String, page: Int): String = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
        .addQueryParameter("sort", sort)
        .addQueryParameter("filter[status]", "2,1")
        .addQueryParameter("page", page.toString())
        .build()
        .toString()

    private fun parseMangaPage(document: Document, page: Int): MangasPage {
        val mangaList = document.select("div.manga-vertical").map { element ->
            val linkElement = element.selectFirst("div.p-2 a")!!
            SManga.create().apply {
                setUrlWithoutDomain(linkElement.absUrl("href"))
                title = linkElement.text()
                thumbnailUrl = element.selectFirst("div.cover")?.extractBackgroundImage()
            }
        }

        val hasNextPage = document.selectFirst("a[href*='page=${page + 1}']") != null

        return MangasPage(mangaList, hasNextPage)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(getDocument(listingUrl("-updated_at", page)), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder().apply {
            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> addQueryParameter("sort", filter.toUriPart())
                    is GenreFilter -> {
                        val selectedGenres = filter.state
                            .filter { it.state }
                            .joinToString(",") { it.id }
                        if (selectedGenres.isNotEmpty()) {
                            addQueryParameter("filter[accept_genres]", selectedGenres)
                        }
                    }
                    else -> {}
                }
            }

            if (query.isNotBlank()) {
                addQueryParameter("keyword", query)
            }
            addQueryParameter("page", page.toString())
        }.build()

        return parseMangaPage(getDocument(url.toString()), page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val mangaUrl = "/truyen/$slug"
        return parseMangaDetails(getDocument("$baseUrl$mangaUrl"), mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getDocument(getMangaUrl(manga))
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(document: Document, url: String): SManga = SManga(
        url = url,
        title = document.selectFirst("span.grow.text-lg")!!.text(),
        author = document.infoRow("Tác giả:")?.select("a")?.joinTextOrNull(),
        genres = document.infoRow("Thể loại:")?.select("a")?.eachText().orEmpty(),
        thumbnailUrl = document.selectFirst("div.cover-frame div.cover, div.cover-frame")?.extractBackgroundImage(),
        description = MarkdownDescription.Builder()
            .description(document.selectFirst("div.mg-plot")?.apply { selectFirst("> p.font-semibold")?.remove() })
            .build(),
        altTitles = listOfNotNull(document.infoRow("Tên khác:")?.selectFirst("> span:not(.font-semibold)")?.text()),
        extraInfo = listOf(SManga.ExtraInfo("Nhóm dịch", document.infoRow("Nhóm dịch:")?.select("a")?.joinTextOrNull())),
        status = when (document.infoRow("Tình trạng:")?.selectFirst("a")?.text()) {
            "Đã hoàn thành" -> SManga.Status.COMPLETED
            "Đang tiến hành" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        },
    )

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = getDocument(getMangaUrl(manga))
        val relatedSection = document.select("h5")
            .firstOrNull { it.text() == "Có thể bạn thích" }
            ?.parent()
            ?: return emptyList()

        return relatedSection.select("div.flex.gap-2.w-full").mapNotNull { card ->
            val link = card.selectFirst("a[href*=/truyen/]") ?: return@mapNotNull null

            SManga.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                title = link.text()
                thumbnailUrl = card.selectFirst("div.cover-sm")?.extractBackgroundImage()
            }
        }.distinctBy { it.url }
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("ul.overflow-y-auto a[href*=/truyen/]").mapNotNull { chapterElement ->
        val chapterName = chapterElement.selectFirst("div.grow span.text-ellipsis, div.grow span.truncate")
            ?.textOrNull()
            ?: return@mapNotNull null

        SChapter.create().apply {
            setUrlWithoutDomain(chapterElement.absUrl("href"))
            name = chapterName
            dateUpload = dateFormat.tryParseDateTime(chapterElement.selectFirst("span.timeago[datetime]")?.attr("datetime"), zone)
        }
    }.distinctBy { it.url }

    override suspend fun getPageList(chapter: SChapter): List<Page> = getDocument(getChapterUrl(chapter))
        .select("div.text-center > img.max-w-full")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = getDocument("$baseUrl/tim-kiem")
        .select("label")
        .mapNotNull { element ->
            val id = genreIdRegex.matchEntire(element.attr("@click"))
                ?.groupValues
                ?.get(1)
                ?: return@mapNotNull null
            val name = element.textOrNull() ?: return@mapNotNull null
            GenreOption(name, id)
        }
        .distinctBy { it.id }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    // The site's password page, served in place of any page while it's switched on
    private suspend fun getDocument(url: String): Document {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val gate = document.findPasswordGate() ?: return document

        submitPassword(gate, document, url)

        return client.get(url, Fetch.DOCUMENT).asJsoup().also {
            if (it.findPasswordGate() != null) throw Exception("Sai mật khẩu truy cập website, hãy kiểm tra trong cài đặt")
        }
    }

    private fun Document.findPasswordGate(): LivewireComponent? = selectFirst("[wire:initial-data*=enter-secret]")
        ?.attr("wire:initial-data")
        ?.parseAs<LivewireComponent>()

    private suspend fun submitPassword(gate: LivewireComponent, document: Document, pageUrl: String) {
        val csrfToken = livewireTokenRegex.find(document.selectFirst("script:containsData(livewire_token)")!!.data())!!
            .groupValues[1]
        val password = preferences.getString(PASSWORD_PREF, DEFAULT_PASSWORD)!!.ifEmpty { DEFAULT_PASSWORD }

        val livewireHeaders = headersBuilder()
            .set("X-CSRF-TOKEN", csrfToken)
            .set("X-Livewire", "true")
            .set("Accept", "text/html, application/xhtml+xml")
            .build()

        val message = LivewireMessage(
            fingerprint = gate.fingerprint,
            serverMemo = gate.serverMemo,
            updates = listOf(
                LivewireUpdate("syncInput", SyncInputPayload("s1", "password", password).toJsonElement()),
                LivewireUpdate("callMethod", CallMethodPayload("c1", "submit", emptyList()).toJsonElement()),
            ),
        )

        client.post(
            "$baseUrl/livewire/message/enter-secret",
            livewireHeaders,
            Fetch.XHR.from(pageUrl),
            message.toJsonRequestBody(),
        ).close()
    }

    private fun Document.infoRow(label: String): Element? = selectFirst("div:has(> span.font-semibold:containsOwn($label))")

    private fun Elements.joinTextOrNull(): String? = takeIf { it.isNotEmpty() }?.joinToString { it.text() }

    private fun Element.extractBackgroundImage(): String? = backgroundImageRegex.find(attr("style"))?.groupValues?.get(1)

    companion object {
        private const val PASSWORD_PREF = "website_password"
        private const val DEFAULT_PASSWORD = "5"

        private val backgroundImageRegex = Regex("""background-image:\s*url\(['"]?(.*?)['"]?\)""")
        private val genreIdRegex = Regex("""toggleGenre\('(\d+)'\)""")
        private val livewireTokenRegex = Regex("""livewire_token\s*=\s*'([^']+)'""")
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    }
}
