package eu.kanade.tachiyomi.extension.en.myhentaicomics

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MyHentaiComics : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseComicListing("$baseUrl/views/$page".toHttpUrl())

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseComicListing("$baseUrl/gallery/$page".toHttpUrl())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sortFilter = filters.firstInstanceOrNull<SortFilter>()
        val selectedTags = listOf(CATEGORY_GROUP, GROUP_GROUP).flatMap { groupName ->
            (filters.firstOrNull { it.name == groupName } as? Filter.Group<*>)
                ?.state.orEmpty()
                .filterIsInstance<TagCheckBox>()
                .filter { it.state }
                .map { it.id }
        }
        val names = filters.firstInstanceOrNull<NameFilter>()?.state?.trim().orEmpty()

        // The site ANDs repeated tags[], so each name becomes a separate filter.
        val nameIds = namesIn(names).map { resolveName(it) ?: return MangasPage(emptyList(), false) }

        // /search accepts the title query, tag IDs, and sorting in one request.
        val url = "$baseUrl/search/$page".toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) {
                addQueryParameter("query", query)
            }
            selectedTags.forEach { addEncodedQueryParameter("tags[]", it) }
            nameIds.forEach { addEncodedQueryParameter("tags[]", it) }
            sortFilter?.toUriPart()?.takeIf(String::isNotEmpty)?.let {
                addQueryParameter("sorting", it)
            }
        }.build()

        return parseComicListing(url)
    }

    private fun namesIn(raw: String): List<String> = raw.split(',', ';').map(String::trim).filter(String::isNotEmpty)

    private suspend fun resolveName(name: String): String? {
        // Two characters still cover short catalogue names without the one-character response.
        if (name.length < MIN_TAG_QUERY_LENGTH) return null
        return searchTags(name)
            .firstOrNull { it.text.equals(name, ignoreCase = true) }
            ?.id
            ?.toString()
    }

    private suspend fun searchTags(term: String): List<TagOption> {
        val url = "$baseUrl/tags".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<TagOption>>()
    }

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val categories = client.get("$baseUrl/tag/category", Fetch.DOCUMENT).asJsoup()
            .select("div.catagory-inner a[href*='/gallery/category/']")
            .mapNotNull { el ->
                val id = el.attr("href").substringAfterLast('/')
                val name = el.selectFirst("h2")?.text()
                if (id.isNotEmpty() && !name.isNullOrEmpty()) NamedTag(name, id) else null
            }

        val groups = client.get("$baseUrl/tag/group", Fetch.DOCUMENT).asJsoup()
            .select("#myList a.listNavItem")
            .mapNotNull { el ->
                val id = el.attr("href").substringAfterLast('/')
                val name = el.text().replace(TAG_COUNT_REGEX, "").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) NamedTag(name, id) else null
            }

        return FilterData(categories, groups).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val parsed = data?.parseAs<FilterData>()
        return FilterList(
            buildList {
                add(SortFilter())
                if (parsed?.categories?.isNotEmpty() == true) {
                    add(Filter.Separator())
                    add(TagCheckBoxGroup(CATEGORY_GROUP, parsed.categories))
                }
                if (parsed?.groups?.isNotEmpty() == true) {
                    add(Filter.Separator())
                    add(TagCheckBoxGroup(GROUP_GROUP, parsed.groups))
                }
                add(Filter.Separator())
                add(Filter.Header("Exact names; separate with commas or semicolons"))
                add(NameFilter())
            },
        )
    }

    private suspend fun parseComicListing(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("li.item:not(.image-block) .comic-inner a").map { el ->
            SManga(
                // Keep the existing path format so current library entries remain compatible.
                url = el.absUrl("href").toHttpUrl().encodedPath,
                title = el.select("h2.comic-name").text(),
                thumbnailUrl = el.selectFirst("img")?.absUrl("src")?.encodeSpaces(),
            )
        }
        return MangasPage(mangas, document.selectFirst("li.next a") != null)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val descriptionDiv = document.selectFirst("div.comic-description")
        val categories = descriptionDiv
            ?.select("a[href*='/gallery/category/']")
            ?.map { it.text() }
            .orEmpty()
        val artists = descriptionDiv
            ?.select("a[href*='/gallery/artist/']")
            ?.map { it.text() }
            .orEmpty()
        val groups = descriptionDiv
            ?.select("a[href*='/gallery/group/']")
            ?.map { it.text() }
            .orEmpty()
        val parodies = descriptionDiv
            ?.select("a[href*='/gallery/parody/']")
            ?.map { it.text() }
            .orEmpty()
        val pagesText = descriptionDiv
            ?.select("div")
            ?.firstOrNull { it.ownText().startsWith("Pages:") }
            ?.text()
        val artistsText = artists.joinToString().ifEmpty { null }

        val updatedManga = manga.apply {
            title = descriptionDiv?.selectFirst("h1")?.text() ?: title
            thumbnailUrl = document.selectFirst("div.comic-cover img")?.absUrl("src")?.encodeSpaces()
            author = artistsText
            artist = artistsText
            genres = categories + artists + groups + parodies
            status = SManga.Status.COMPLETED
            description = pagesText?.takeIf(String::isNotBlank)
        }

        // Details and chapters share this document, so both are returned regardless of the flags.
        val firstPageHref = document.selectFirst("div.comic-cover a")?.absUrl("href")
        val updatedChapters = if (firstPageHref == null) {
            emptyList()
        } else {
            val comicId = firstPageHref
                .substringAfter("/gallery/show/")
                .substringBefore("/")
            listOf(
                SChapter(
                    url = "/gallery/show/$comicId/1",
                    name = "Chapter 1",
                    chapterNumber = 1f,
                    dateUpload = 0L,
                ),
            )
        }
        return SMangaUpdate(updatedManga, updatedChapters)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val galleryIndex = segments.indexOf("gallery")
        if (galleryIndex < 0) return null
        val kind = segments.getOrNull(galleryIndex + 1) ?: return null
        if (kind != "thumbnails" && kind != "show") return null
        val comicId = segments.getOrNull(galleryIndex + 2)
            ?.takeIf { id -> id.isNotEmpty() && id.all(Char::isDigit) }
            ?: return null

        val canonicalUrl = "/gallery/thumbnails/$comicId"
        val document = client.get("$baseUrl$canonicalUrl", Fetch.DOCUMENT).asJsoup()
        val title = document.selectFirst("div.comic-description h1")?.text() ?: return null
        return SManga(
            url = canonicalUrl,
            title = title,
            thumbnailUrl = document.selectFirst("div.comic-cover img")?.absUrl("src")?.encodeSpaces(),
        )
    }

    // Each reader page names its own file because extensions vary within a chapter.
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        // The comic ID from the request URL: /gallery/show/59109/1
        val comicId = document.location()
            .substringAfter("/gallery/show/")
            .substringBefore("/")

        // The highest page number the reader links to; the site paginates 1..N with no
        // gaps, so this is also the number of images.
        val totalPages = document
            .select("ul li a[href*='/gallery/show/$comicId/']")
            .mapNotNull { it.attr("href").substringAfterLast("/").toIntOrNull() }
            .maxOrNull() ?: 1

        // The URL is the reader page, the only place that says what this page's file is.
        return (1..totalPages).map { page ->
            Page(page - 1, url = "/gallery/show/$comicId/$page")
        }
    }

    /**
     * Resolves one page's image from its reader page, which is where the site names the
     * file: the extension is per page ("004.gif" next to "003.jpg"), so nothing about the
     * neighbouring pages can be assumed.
     *
     * The reader asks for pages as they come into view, so a chapter only pays for what is
     * actually read or downloaded. No cache here: the reader stores the resolved URL on the
     * page, so a second map would only duplicate state that already outlives the call.
     */
    override suspend fun getImageUrl(page: Page): String {
        val pageUrl = if (page.url.startsWith("http")) page.url else baseUrl + page.url
        val slide = client.get(pageUrl, Fetch.DOCUMENT).asJsoup()
            .selectFirst("ul.gallery-slide")

        val imageUrl = slide?.selectFirst("img")
            ?.absUrl("src")
            ?: throw Exception("No image on ${page.url}")

        return imageUrl.encodeSpaces()
    }

    private fun String.encodeSpaces(): String = replace(" ", "%20")

    companion object {
        private val TAG_COUNT_REGEX = Regex("""\s*\(\d+\)$""")
        private const val CATEGORY_GROUP = "Categories"
        private const val GROUP_GROUP = "Groups"
        private const val MIN_TAG_QUERY_LENGTH = 2
    }
}
