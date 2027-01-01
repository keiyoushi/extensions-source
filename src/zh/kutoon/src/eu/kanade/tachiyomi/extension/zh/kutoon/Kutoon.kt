package eu.kanade.tachiyomi.extension.zh.kutoon

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random
import kotlin.time.Clock

@Source
abstract class Kutoon :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang,
        baseLanguage = "zh",
        availableLanguages = setOf("zh", "zh-Hant"),
        classLoader = this::class.java.classLoader!!,
    )

    private val langUrl get() = if (lang == "zh-Hant") "$baseUrl/$ZH_HANT" else baseUrl

    // A new visitor id per request: the reader asks for a slider check after about 18 chapters per id
    override fun OkHttpClient.Builder.configureClient() = apply {
        addCookie { listOf("viewId" to "${Clock.System.now().toEpochMilliseconds()}${Random.nextInt(10000).toString().padStart(4, '0')}") }
        addInterceptor(ImageDecryptInterceptor())
    }

    // The site writes ratings with the language's decimal separator, even in its JSON-LD
    @Suppress("KeiBrowserManagedHeader")
    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("Accept-Language", lang)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getCategoryPage(page, mapOf("sort" to "popular"))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCategoryPage(page, emptyMap())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) {
            val url = "$langUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addPageParameter(page)
                .build()
            val document = client.get(url, Fetch.DOCUMENT).asJsoup()
            val mangas = document.select(".sbox a.res").map { it.toSManga(".th img") }
            return MangasPage(mangas, document.selectFirst(".pager a[rel=next]") != null)
        }

        val channelFilter = filters.firstInstanceOrNull<ChannelFilter>()
        val channel = channelFilter?.value
        val tag = channelFilter?.let { filters.firstInstanceOrNull<TagGroup>()?.tag(it.state) }
        val path = listOfNotNull("category", channel, tag.takeIf { channel != null })
        val params = buildMap {
            if (channel == null) tag?.let { put("tag", it) }
            filters.filterIsInstance<QueryFilter>().forEach { filter -> filter.value?.let { put(filter.param, it) } }
        }
        return getCategoryPage(page, params, path)
    }

    private suspend fun getCategoryPage(
        page: Int,
        params: Map<String, String>,
        path: List<String> = listOf("category"),
    ): MangasPage {
        val url = langUrl.toHttpUrl().newBuilder().apply {
            path.forEach(::addPathSegment)
            params.forEach { (name, value) -> addQueryParameter(name, value) }
            addPageParameter(page)
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("#grid a.poster").map { it.toSManga(".cv img") }
        return MangasPage(mangas, document.selectFirst(".pager a[rel=next]") != null)
    }

    // The site redirects page=1 to the url without it
    private fun HttpUrl.Builder.addPageParameter(page: Int) = apply {
        if (page > 1) addQueryParameter("page", page.toString())
    }

    private fun Element.toSManga(coverSelector: String) = SManga(
        url = absUrl("href").toHttpUrl().pathSegments.last(),
        title = attrOrNull("title")!!,
        thumbnailUrl = selectFirst(coverSelector)?.absUrl("data-src"),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.dropWhile { it == ZH_HANT }
        if (segments.size < 2 || segments[0] != "comic") return null
        val slug = segments[1]
        return parseDetails(client.get("$langUrl/comic/$slug", Fetch.DOCUMENT).asJsoup(), slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document, manga.url))
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".aside a.item")
        .map { it.toSManga(".th img") }

    private fun parseDetails(document: Document, slug: String): SManga {
        val info = document.selectFirst(".cm_main")!!
        val marks = info.select(".cm_marks .mark").map { it.text() }
        val linkedData = document.select("script[type=application/ld+json]").map { it.data().parseAs<LinkedDataDto>() }
        val channel = linkedData.firstNotNullOfOrNull { it.itemListElement }?.firstOrNull { it.isChannel() }?.name
        val rating = linkedData.firstNotNullOfOrNull { it.aggregateRating }
        val format = marks.firstOrNull { it in LONG_STRIP_MARKS }
        return SManga(
            url = slug,
            title = info.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst(".cm_cover img")?.absUrl("data-src"),
            author = info.select(".cm_by a").joinToString { it.text() }.ifEmpty { null },
            status = when (marks.firstOrNull()) {
                "连载中", "連載中" -> SManga.Status.ONGOING
                "已完结", "已完結" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            contentRating = if ("18+" in marks) SManga.ContentRating.Adults else null,
            readingMode = if (format != null) SManga.ReadingMode.LongStrip else null,
            genres = listOfNotNull(format, channel) + info.select(".cm_tags a").map { it.text() },
            description = MarkdownDescription.Builder()
                .info(*info.select(".cm_stats > span:not(.star)").map { it.text() }.toTypedArray())
                .description(info.selectFirst(".cm_brief"))
                .build(),
            rating = SManga.Rating.of(rating?.ratingValue, max = 10, votes = rating?.ratingCount),
        )
    }

    private fun parseChapters(document: Document, slug: String): List<SChapter> {
        val showPaid = preferences.getBoolean(SHOW_PAID_PREF, false)
        return document.select("#eps a.ep").mapNotNull { element ->
            val paid = element.selectFirst(".side .mark.coin") != null
            if (paid && !showPaid) return@mapNotNull null
            val name = element.selectFirst(".tx b")!!.text()
            SChapter(
                url = "$slug/${element.absUrl("href").toHttpUrl().pathSegments.last()}",
                name = if (paid) "🔒 $name" else name,
                dateUpload = DATE_FORMAT.tryParseDate(element.selectFirst(".tx small")?.ownText()?.substringBefore(" "), ZONE),
            )
        }.reversed()
    }

    override fun getMangaUrl(manga: SManga) = "$langUrl/comic/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$langUrl/comic/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val reader = document.selectFirst(".comic_chapter_box")!!
        when (reader.attr("code")) {
            "0" -> Unit
            "1" -> throw Exception(intl["chapter_login"])
            "444" -> throw Exception(intl["chapter_quota"])
            "478" -> throw Exception(intl["chapter_verify"])
            else -> throw Exception(intl["chapter_locked"])
        }
        val key = reader.attrOrNull("data-k")?.let { ImageDecryptInterceptor.unwrapPageKey(it).toHexString() }
        return document.select("#content > img[data-src]").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("data-src").toHttpUrl().newBuilder().fragment(key).build().toString())
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val category = client.get("$langUrl/category", Fetch.DOCUMENT).asJsoup()
        val rows = category.select(".filters > .filter_row")
        val channels = rows[0].toSelectData(depth = 1)
        val tags = channels.options.map { channel ->
            val document = channel.value?.let { client.get("$langUrl/category/$it", Fetch.DOCUMENT).asJsoup() } ?: category
            document.select(".filters > .filter_row")[1].toSelectData(depth = 2).let { SelectData(channel.name, it.options) }
        }
        val queries = listOf("region" to rows[2], "status" to rows[3], "price" to rows[4]).map { (param, row) ->
            QueryData(param, row.toSelectData(depth = 1))
        }
        val sort = SelectData(intl["sort_title"], category.select(".toolbar .seg a").map { it.toOption(depth = 1) })
        return FilterData(channels, rows[1].selectFirst("> span")!!.text(), tags, queries + QueryData("sort", sort)).toJsonElement()
    }

    private fun Element.toSelectData(depth: Int) = SelectData(selectFirst("> span")!!.text(), select(".opts a").map { it.toOption(depth) })

    // Option links put the value in a query parameter or in the path, depending on the filter
    private fun Element.toOption(depth: Int): FilterOption {
        val url = absUrl("href").toHttpUrl()
        val value = url.queryParameterNames.firstOrNull()?.let(url::queryParameter)
            ?: url.pathSegments.getOrNull(url.pathSegments.indexOf("category") + depth)
        return FilterOption(text(), value)
    }

    override fun getFilterList(data: JsonElement?): FilterList = buildFilterList(data?.parseAs<FilterData>())

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_PAID_PREF
            title = intl["show_paid_title"]
            summary = intl["show_paid_summary"]
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    companion object {
        private const val SHOW_PAID_PREF = "show_paid"
        private val LONG_STRIP_MARKS = setOf("条漫", "條漫")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
        private val ZONE = ZoneId.of("Asia/Shanghai")
        const val ZH_HANT = "zh-hant"
    }
}
