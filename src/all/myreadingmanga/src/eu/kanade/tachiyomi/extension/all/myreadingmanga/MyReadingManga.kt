package eu.kanade.tachiyomi.extension.all.myreadingmanga

import android.webkit.URLUtil
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.selectLast
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)

@Source
abstract class MyReadingManga : KeiSource() {

    private val langSlug get() = LANG_SLUGS.getValue(lang)

    private var langTermId: Int? = null

    // Random value for the WebView, stripped from the app's own requests
    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("X-Requested-With", List((1..20).random()) { (('a'..'z') + ('A'..'Z')).random() }.joinToString(""))

    override fun OkHttpClient.Builder.configureClient() = addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().removeHeader("X-Requested-With").build())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val termId = langTermId ?: client.get(
            baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("wp-json/wp/v2/lang")
                .addQueryParameter("slug", langSlug)
                .addQueryParameter("_fields", "id")
                .build(),
            Fetch.XHR,
        ).parseAs<List<LangTerm>>().firstOrNull()?.id?.also { langTermId = it }
            ?: throw Exception("Language $langSlug not found")

        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("wp-json/wordpress-popular-posts/v1/popular-posts")
            .addQueryParameter("range", "last7days")
            .addQueryParameter("taxonomy", "lang")
            .addQueryParameter("term_id", termId.toString())
            .addQueryParameter("limit", POPULAR_LIMIT.toString())
            .addQueryParameter("offset", ((page - 1) * POPULAR_LIMIT).toString())
            .addQueryParameter("_embed", "wp:featuredmedia")
            .addQueryParameter("_fields", "link,title,class_list,_links,_embedded")
            .build()
        val posts = client.get(url, Fetch.XHR).parseAs<List<PopularPost>>()
        val mangas = posts.filterNot { "category-video" in it.classList }.map { post ->
            SManga(
                url = getUrlWithoutDomain(post.link),
                title = cleanTitle(Parser.unescapeEntities(post.title.rendered, false)),
                thumbnailUrl = post.embedded?.featuredMedia?.firstOrNull()?.sourceUrl,
            )
        }
        return MangasPage(mangas, posts.size == POPULAR_LIMIT)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("lang/$langSlug/")
            .apply { if (page > 1) addPathSegments("page/$page/") }
            .build()
        return searchMangaParse(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("page/$page/")
            .addQueryParameter("s", query)
            .apply { filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) } }
            .build()
        return searchMangaParse(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun searchMangaParse(document: Document): MangasPage {
        // video posts have no readable pages
        val mangas = document.select("article:not(.category-video)").map { element ->
            buildManga(element.selectFirst("a[rel]")!!, element.selectFirst("a.entry-image-link img"))
        }
        val hasNextPage = document.selectFirst("li.pagination-next") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun buildManga(titleElement: Element, thumbnailElement: Element?): SManga = SManga(
        url = getUrlWithoutDomain(titleElement.absUrl("href")),
        title = cleanTitle(titleElement.text()),
        // Full-size image of the resized listing thumbnail
        thumbnailUrl = thumbnailElement?.let(::getImage)?.replace(THUMBNAIL_SIZE_REGEX, ""),
    )

    private fun getImage(element: Element): String? {
        val url = listOf("data-src", "data-cfsrc", "src")
            .firstOrNull { element.attr(it).contains(EXTENSION_REGEX) }
            ?.let(element::absUrl)
            ?: element.absUrl("data-lazy-src")
        return url.takeIf { URLUtil.isValidUrl(it) }
    }

    private fun String.slug() = toHttpUrl().pathSegments.last { it.isNotEmpty() }

    private fun cleanTitle(title: String): String {
        val withoutTags = title.replace(TITLE_REGEX, "").trim()
        return withoutTags.substringBeforeLast("(").trim().ifEmpty { withoutTags }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.first().ifEmpty { return null }
        val manga = SManga(url = "/$slug/", title = "")
        val response = client.get(getMangaUrl(manga), Fetch.DOCUMENT, ensureSuccess = false)
        if (!response.isSuccessful) {
            response.close()
            return null
        }
        val document = response.asJsoup()
        // Unknown paths redirect to a guessed post
        val isPost = document.body().hasClass("single-post") && document.selectFirst("article.category-video") == null
        if (document.location().toHttpUrl().pathSegments.first() != slug || !isPost) return null
        return manga.apply {
            parseDetails(document)
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(manga.apply { parseDetails(document) }, chapterListParse(document))
    }

    private fun SManga.parseDetails(document: Document) {
        val header = document.selectFirst("header.entry-header")!!
        val heading = header.selectFirst("h1")!!.text()
        val creators = header.select(".entry-creator a").joinToString { it.text() }.ifEmpty { null }
        title = cleanTitle(heading)
        document.selectFirst("meta[property=og:image]")?.absUrl("content")?.let { thumbnailUrl = it }
        author = creators
        artist = creators
        status = when (header.selectFirst("a[href*=/status/]")?.text()) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            "Licensed" -> SManga.Status.LICENSED
            "Hiatus" -> SManga.Status.ON_HIATUS
            "Discontinued" -> SManga.Status.CANCELLED
            "Dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .description(heading)
            .description(document.select(".entry-content p:not(p:containsOwn(|)):not(.chapter-class + p)").joinToString("\n\n") { it.text() })
            .build()
        // Groups aren't listed per part
        extraInfo = listOf(SManga.ExtraInfo("Scanlated by", header.select("a[href*=/group/]").map { it.text() }))
        genres = header.select(".entry-categories a, a[href*=/genre/], .entry-tags a").map { it.text() }
    }

    private fun chapterListParse(document: Document): List<SChapter> {
        val date = dateFormat.tryParseDate(document.selectFirst(".entry-time")?.text())
        // Last part number of a pagination that elides the middle ones (1 2 3 4 .. 7 8 9 Next)
        val lastPart = document.selectLast("a[class=page-numbers]")?.text()?.toIntOrNull() ?: 1
        return (lastPart downTo 1).map { part ->
            SChapter(url = getUrlWithoutDomain("${document.location()}/$part"), name = "Part $part", dateUpload = date)
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        // Linked images are ad banners
        return (document.select("div.entry-content img:not(a img)") + document.select("div.separator img[data-src]"))
            .mapNotNull { getImage(it) }
            .distinct()
            .mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        suspend fun fetchTermIndex(path: String): List<Pair<String, String>> = client.get(baseUrl.toHttpUrl().resolve("/$path/")!!, Fetch.DOCUMENT).asJsoup()
            .select(".tag-groups-alphabetical-index a")
            .map { it.selectFirst(".tag-groups-label")!!.text() to it.absUrl("href").slug() }

        // Genres the site's search filters by; it leaves hidden ones out of the sitemap
        val listedGenres = client.get(baseUrl.toHttpUrl().resolve("/genre-sitemap.xml")!!, Fetch.DOCUMENT).asJsoup(Parser.xmlParser())
            .select("loc")
            .map { it.text().slug() }
            .toSet()

        val genresUrl = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("wp-json/wp/v2/genre")
            .addQueryParameter("per_page", "100")
            .addQueryParameter("_fields", "name,slug")
            .build()

        return FilterData(
            genres = client.get(genresUrl, Fetch.XHR)
                .parseAs<List<Term>>()
                .filter { it.slug in listedGenres }
                .map { Parser.unescapeEntities(it.name, false) to it.slug },
            tags = fetchTermIndex("tags"),
            categories = fetchTermIndex("cats"),
            pairings = fetchTermIndex("pairing"),
            groups = fetchTermIndex("group"),
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>(
            EnforceLanguageFilter(langSlug),
            SortFilter(),
            StatusFilter(),
        )

        data?.parseAs<FilterData>()?.also {
            filters += GenreFilter(it.genres)
            filters += TagFilter(it.tags)
            filters += CatFilter(it.categories)
            filters += PairingFilter(it.pairings)
            filters += ScanGroupFilter(it.groups)
        }

        return FilterList(filters)
    }

    companion object {
        private const val POPULAR_LIMIT = 30
        private val LANG_SLUGS = mapOf(
            "ar" to "arabic",
            "id" to "bahasa",
            "zh" to "chinese",
            "en" to "english",
            "de" to "german",
            "it" to "italian",
            "ja" to "jp",
            "ko" to "korean",
            "pt-BR" to "portuguese",
            "ru" to "russian",
            "es" to "spanish",
            "tr" to "turkish",
            "vi" to "vietnamese",
        )
        private val THUMBNAIL_SIZE_REGEX = Regex("""-\d+x\d+(?=\.\w+$)""")
        private val EXTENSION_REGEX = Regex("""\.(jpg|png|jpeg|webp)""")
        private val TITLE_REGEX = Regex("""\[[^]]*]""")
    }
}
