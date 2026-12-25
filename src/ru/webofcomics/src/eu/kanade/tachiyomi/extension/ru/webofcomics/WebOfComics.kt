package eu.kanade.tachiyomi.extension.ru.webofcomics

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class WebOfComics :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val russianTitles get() = preferences.getBoolean(PREF_RUSSIAN_TITLES, false)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::checkPageInterceptor)
        .addInterceptor(ImageHostInterceptor())
        .rateLimit(5) { it.host == baseUrl.toHttpUrl().host && it.pathSegments[0] !in IMAGE_PATHS }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getFilteredList(page, FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getFilteredList(page, FilterList(SortFilter("date")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val text = query.trim()
        if (text.isEmpty()) return getFilteredList(page, filters)
        if (text.length < 3) throw Exception("Введите не менее 3 символов")

        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("search")
            .addPathSegment(text)
            .addPage(page)
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup().toMangasPage()
    }

    private suspend fun getFilteredList(page: Int, filters: FilterList): MangasPage {
        val section = filters.firstInstanceOrNull<SectionFilter>()?.selected
        val params = EXCLUDED.mapValuesTo(sortedMapOf()) { it.value.toMutableList() }
        if (section != null) params["comicsormanga"] = mutableListOf(section.value)
        filters.filterIsInstance<ParamFilter>().forEach { it.addTo(params, section) }

        val sort = filters.firstInstance<SortFilter>()
        // Sorted and with + for spaces, anything else is redirected
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("f")
            params.forEach { (key, values) -> addPathSegment("$key=${values.joinToString(",").replace(' ', '+')}") }
            addPathSegment("sort=${sort.field(section)}")
            addPathSegment("order=${sort.order}")
            addPage(page)
        }.build()
        // Without this header the site serves its home page
        val xhrHeaders = headersBuilder().set("X-Requested-With", "XMLHttpRequest").build()
        return client.get(url, xhrHeaders, Fetch.XHR).asJsoup().toMangasPage()
    }

    private fun HttpUrl.Builder.addPage(page: Int) = apply {
        if (page > 1) addPathSegment("page").addPathSegment(page.toString())
        addPathSegment("")
    }

    private fun Document.toMangasPage() = MangasPage(
        select(".movie-item").map { card ->
            val link = card.selectFirst("a.movie-title")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().postId()!!,
                title = displayTitle(link.ownText(), link.selectFirst("div")!!.text()),
                thumbnailUrl = card.selectFirst(".movie-img img")?.coverUrl(),
            )
        },
        hasNextPage = selectFirst(".pnext a") != null,
    )

    private fun displayTitle(original: String, russian: String) = if (russianTitles) russian else original

    private fun Element.coverUrl() = absUrl("data-src").replace("/thumbs/", "/")

    /** The id in a `/<section>/<publisher>/<id>-<slug>.html` address. */
    private fun HttpUrl.postId() = pathSegments.last().substringBefore("-").toIntOrNull()?.toString()

    private fun postUrl(id: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("index.php")
        .addQueryParameter("newsid", id)
        .build()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host && url.host != "webofcomics.com") return null
        val postId = url.postId() ?: return null
        val id = when (url.pathSegments[0]) {
            in SECTIONS.map { it.value.lowercase() } -> postId
            "readcomics" -> client.get(postUrl(postId), Fetch.DOCUMENT).asJsoup()
                .selectFirst(".topmenureturn")!!.absUrl("href").toHttpUrl().postId()!!
            else -> return null
        }
        return client.get(postUrl(id), Fetch.DOCUMENT).asJsoup().toManga(id)
    }

    override fun getMangaUrl(manga: SManga): String = postUrl(manga.url).toString()

    override fun getChapterUrl(chapter: SChapter): String = postUrl(chapter.url).toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toManga(manga.url), document.toChapters())
    }

    private fun Document.toManga(id: String): SManga {
        // The desktop and mobile pages share these links
        val (fieldLinks, publisherLinks) = select(".mi-item a, .fullmobhead a").partition { "/xfsearch/" in it.attr("href") }
        val fields = fieldLinks.groupBy({ it.absUrl("href").toHttpUrl().pathSegments[1] }, { it.text() })
        fun field(name: String) = SECTIONS.flatMap { fields[name + it.fieldSuffix].orEmpty() }

        val original = selectFirst("h1")!!.text()
        val russian = selectFirst("h2")!!.text()
        val title = displayTitle(original, russian)
        val formats = field("format")
        val creators = infoText("Создатели")?.let(::parseCreators).orEmpty()

        return SManga(
            url = id,
            initialized = true,
            title = title,
            altTitles = (listOf(original, russian) + infoText("Ещё названия")?.split(" / ").orEmpty()).distinct() - title,
            thumbnailUrl = selectFirst(".m-img img, .fullmobhead img")?.coverUrl(),
            // Creators without a role count as authors
            author = (field("author") + creators.withRole("сценарий", "")).joinToString().ifEmpty { null },
            artist = (field("artist") + creators.withRole("художник", "карандаш")).joinToString().ifEmpty { null },
            status = when ((field("translatestatus") + field("status")).firstOrNull()) {
                "Продолжается" -> SManga.Status.ONGOING
                "Завершён" -> SManga.Status.COMPLETED
                "Заморожен" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (val type = field("type").firstOrNull()) {
                "Индонезийский" -> "id"
                else -> comicTypeLanguage(type)
            },
            contentRating = when (field("age").firstOrNull()) {
                "G", "PG" -> SManga.ContentRating.Everyone
                "PG-13" -> SManga.ContentRating.Teen
                "R" -> SManga.ContentRating.Mature
                "NC-17" -> SManga.ContentRating.Adults
                else -> null
            },
            rating = selectFirst(".multirating-itog-votes")?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { votes ->
                SManga.Rating.of(selectFirst(".multirating-itog-rateval")?.text()?.toDoubleOrNull(), 10, votes)
            },
            description = selectFirst(".m-desc .slice-this")?.let { synopsis ->
                synopsis.selectFirst("div:has(> b)")?.remove()
                synopsis.takeIf { it.text() != "Описание отсутствует." }
                    ?.let { MarkdownDescription.Builder().description(it).build() }
            },
            genres = field("type") + field("genre") + field("tags"),
            extraInfo = listOf(
                SManga.ExtraInfo("Издательство", publisherLinks.map { it.text() }),
                SManga.ExtraInfo("Год", field("year").filter { it != "0000" }),
                SManga.ExtraInfo("Формат", formats),
            ),
            stats = SManga.Stats(
                views = (selectFirst(".fullviewsmob")?.text() ?: infoText("Просмотров"))?.replace(" ", "")?.toLongOrNull(),
                likes = parseLikes(),
            ),
            readingMode = SManga.ReadingMode.LongStrip.takeIf { "Вебтун" in formats },
        )
    }

    private fun Document.infoText(label: String) = selectFirst(".mi-item span:contains($label:) + div")?.text()

    /** Pairs of name and roles from `Stan Lee (сценарий, редактор), Jack Kirby (обложка)`; some titles give no roles. */
    private fun parseCreators(text: String) = CREATOR_REGEX.findAll(text).map { it.groupValues[1].trim() to it.groupValues[2].split(", ") }.toList()

    private fun List<Pair<String, List<String>>>.withRole(vararg roles: String) = filter { (_, own) -> roles.any { it in own } }.map { it.first }

    private fun Document.parseLikes(): Long? {
        // Likes minus dislikes, as "+315"
        val balance = selectFirst(".rate3 .ratingtypeplusminus")?.text()?.toLongOrNull() ?: return null
        val votes = selectFirst(".rate3 [data-vote-num-id]")?.text()?.toLongOrNull() ?: return null
        return (balance + votes) / 2
    }

    private fun Document.toChapters(): List<SChapter> = select(".linkstocomics").select("a.forfastnavigation, a.forfastnavigationALT").map { link ->
        val url = link.absUrl("href").toHttpUrl().postId()!!
        // Only the alternate translations name their translator
        val parts = link.text().split(" - Перевод: ")
        val name = parts[0]
        val scanlators = parts.drop(1)
        val match = CHAPTER_REGEX.find(name) ?: return@map SChapter(url = url, name = name, scanlators = scanlators)
        val (volume, chapter, number) = match.destructured
        SChapter(
            url = url,
            // As the reader titles it
            name = "Том $volume. Глава $chapter",
            volume = volume.toInt(),
            number = number.toDouble(),
            scanlators = scanlators,
        )
    }.asReversed()

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".relatedvol a")
        .map { link ->
            // The volumes of a series share their title
            val year = link.selectFirst(".relvolbl:not(.relvolrate)")?.let { " (${it.text()})" }.orEmpty()
            SManga(
                url = link.absUrl("href").toHttpUrl().postId()!!,
                title = link.selectFirst(".relvolttl")!!.text() + year,
            )
        }
        .filter { it.url != manga.url }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#comics img[data-src]")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("data-src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/filter-po-parametram.html", Fetch.DOCUMENT).asJsoup()
        return document.select("form[data-dlefilter]").flatMap { form ->
            val section = form.selectFirst("input[name=comicsormanga]")!!.attr("value")
            form.select("select[multiple]:not([name^=v.]):not([name^=!])").map { select ->
                val param = select.attr("name")
                FilterOptions(
                    section = SECTIONS.first { it.value == section }.name,
                    name = select.attr("data-placeholder"),
                    param = param,
                    options = select.select("option").map { it.text() to it.attr("value") }
                        .filterNot { it.second in EXCLUDED[excludeParam(param)].orEmpty() },
                )
            }
        }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<FilterOptions>>().orEmpty())

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_RUSSIAN_TITLES
            title = "Русские названия"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val PREF_RUSSIAN_TITLES = "russian_titles"

        // Covers, and the chapter images the site hosts itself
        private val IMAGE_PATHS = listOf("uploads", "mangaparser")

        private val CHAPTER_REGEX = Regex("""^(\d+)\. гл\. ((\d+(?:\.\d+)?).*)$""")
        private val CREATOR_REGEX = Regex("""([^,(]+)(?:\(([^)]*)\))?""")

        // What the site's filter form always leaves out; these titles answer 403
        private val EXCLUDED = mapOf(
            "!cat" to listOf("81"),
            "e.age" to listOf("18+", "16+"),
            "v.genre" to listOf("Эротика"),
            "v.genremanga" to listOf("Яой", "Юри", "Этти", "Эротика", "Сёнэн-ай", "Сёдзё-ай", "Омегаверс", "Бара", "Мужская беременность"),
            "v.tags" to listOf("ЛГБТ"),
        )
    }
}
