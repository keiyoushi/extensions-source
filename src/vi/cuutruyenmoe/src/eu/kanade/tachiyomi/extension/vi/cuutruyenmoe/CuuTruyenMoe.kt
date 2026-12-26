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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
        val mangaList = document.select("div.manga-vertical").mapNotNull { element ->
            val linkElement = element.selectFirst("div.p-2 a") ?: return@mapNotNull null
            val slug = linkElement.absUrl("href").toHttpUrl().pathSegments.getOrNull(1)
                ?: return@mapNotNull null
            SManga(
                url = slug,
                title = linkElement.text(),
                thumbnailUrl = element.selectFirst("div.cover")?.extractBackgroundImage(),
            )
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

    override fun getMangaUrl(manga: SManga): String {
        val slug = manga.url.removePrefix("/truyen/")
        return "$baseUrl/truyen/$slug"
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        return parseMangaDetails(getDocument("$baseUrl/truyen/$slug"), slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getDocument(getMangaUrl(manga))
        val team = parseTeam(document)
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url),
            chapters = parseChapterList(document, team),
        )
    }

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val title = document.selectFirst("span.grow.text-lg")!!.text()
        val genres = document.infoRow("Thể loại:")?.select("a")
            ?.map { it.text() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        val team = parseTeam(document)
        val altTitles = document.infoRow("Tên khác:")?.selectFirst("> span:not(.font-semibold)")?.text()
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            ?.distinct()
            .orEmpty()

        return SManga(
            url = url,
            title = title,
            altTitles = altTitles,
            author = document.infoRow("Tác giả:")?.select("a")?.joinTextOrNull(),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it.lowercase() in ADULT_GENRES }) SManga.ContentRating.Adults else null,
            thumbnailUrl = document.selectFirst("div.cover-frame div.cover, div.cover-frame")?.extractBackgroundImage(),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("div.mg-plot")?.apply { selectFirst("> p.font-semibold")?.remove() })
                .build(),
            stats = SManga.Stats(
                views = document.infoRow("Lượt xem:")?.selectFirst(".abbreviation-number")
                    ?.let { it.attr("abbreviation").toLongOrNull() ?: it.text().parseCount() },
                followers = document.parseFollowers(),
            ),
            extraInfo = listOfNotNull(
                team.takeIf { it.isNotEmpty() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                document.infoRow("Code:")?.selectFirst("span.font-bold")?.text()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Code", it) },
                document.infoRow("Lần cuối:")?.selectFirst("span.timeago[datetime]")?.attr("datetime")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Lần cuối", it) },
            ),
            status = parseStatus(document.infoRow("Tình trạng:")?.selectFirst("a")?.text()),
        )
    }

    private fun parseTeam(document: Document): List<String> = document.infoRow("Nhóm dịch:")
        ?.select("a")
        ?.map { it.text() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()

    private fun parseStatus(statusText: String?): SManga.Status {
        val status = statusText?.lowercase().orEmpty()
        return when {
            "hoàn thành" in status -> SManga.Status.COMPLETED
            "tiến hành" in status -> SManga.Status.ONGOING
            "tạm ngưng" in status || "tạm dừng" in status -> SManga.Status.ON_HIATUS
            "hủy" in status || "huỷ" in status -> SManga.Status.CANCELLED
            "dừng" in status || "drop" in status -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun Document.parseFollowers(): Long? = select("span")
        .firstOrNull { it.text().startsWith("Theo dõi (") }
        ?.text()
        ?.substringAfter('(')
        ?.substringBefore(')')
        ?.parseCount()

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = getDocument(getMangaUrl(manga))
        val relatedSection = document.select("h5")
            .firstOrNull { it.text() == "Có thể bạn thích" }
            ?.parent()
            ?: return emptyList()

        return relatedSection.select("div.flex.gap-2.w-full").mapNotNull { card ->
            val link = card.selectFirst("a[href*=/truyen/]") ?: return@mapNotNull null
            val slug = link.absUrl("href").toHttpUrl().pathSegments.getOrNull(1)
                ?: return@mapNotNull null

            SManga(
                url = slug,
                title = link.text(),
                thumbnailUrl = card.selectFirst("div.cover-sm")?.extractBackgroundImage(),
            )
        }.distinctBy { it.url }
    }

    private fun parseChapterList(document: Document, scanlators: List<String>): List<SChapter> = document.select("ul.overflow-y-auto a[href*=/truyen/]").mapNotNull { chapterElement ->
        val chapterName = chapterElement.selectFirst("div.grow span.text-ellipsis, div.grow span.truncate")
            ?.textOrNull()
            ?: return@mapNotNull null
        val href = chapterElement.absUrl("href").toHttpUrl()
        val mangaSlug = href.pathSegments.getOrNull(1) ?: return@mapNotNull null
        val chapterSlug = href.pathSegments.getOrNull(2) ?: return@mapNotNull null

        SChapter(
            url = chapterSlug,
            name = chapterName,
            number = CHAPTER_NUMBER_REGEX.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
            scanlators = scanlators,
            dateUpload = dateFormat.tryParseDateTime(chapterElement.selectFirst("span.timeago[datetime]")?.attr("datetime"), zone),
            stats = SChapter.Stats(
                views = chapterElement.selectFirst(".abbreviation-number")
                    ?.let { it.attr("abbreviation").toLongOrNull() ?: it.text().parseCount() },
            ),
            memo = buildJsonObject {
                put("mangaSlug", mangaSlug)
            },
        )
    }.distinctBy { it.url }

    override fun getChapterUrl(chapter: SChapter): String {
        if (chapter.url.startsWith("/truyen/")) return baseUrl + chapter.url
        val mangaSlug = chapter.memo["mangaSlug"]?.stringOrNull ?: return baseUrl + chapter.url
        return "$baseUrl/truyen/$mangaSlug/${chapter.url}"
    }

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
        private val CHAPTER_NUMBER_REGEX = Regex("""(?i)(?:chapter|chap|chương|chuong)\s*([0-9]+(?:\.[0-9]+)?)""")
        private val ADULT_GENRES = setOf("nsfw", "adult", "18+", "smut", "mature", "ecchi", "hentai", "khỏa thân")
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    }
}
