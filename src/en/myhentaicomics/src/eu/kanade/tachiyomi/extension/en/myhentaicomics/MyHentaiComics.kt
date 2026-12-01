package eu.kanade.tachiyomi.extension.en.myhentaicomics

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MyHentaiComics : KeiSource() {

    /** The fetched filter lists; the only thing that survives between searches. */
    @Volatile
    private var indexes: TagIndexes? = null

    // =============================== Popular ================================

    // Popular = most viewed
    override suspend fun getPopularManga(page: Int): MangasPage = parseComicListing("$baseUrl/views/$page".toHttpUrl())

    // =============================== Latest =================================

    override suspend fun getLatestUpdates(page: Int): MangasPage = parseComicListing("$baseUrl/gallery/$page".toHttpUrl())

    // =============================== Search =================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sortFilter = filters.firstInstanceOrNull<SortFilter>()

        val hasTagGroups = filters.any {
            it is Filter.Group<*> && (it.name == CATEGORY_GROUP || it.name == GROUP_GROUP)
        }
        val selectedNames = listOf(CATEGORY_GROUP, GROUP_GROUP).flatMap { groupName ->
            (filters.firstOrNull { it.name == groupName } as? Filter.Group<*>)
                ?.state.orEmpty()
                .filterIsInstance<Filter.CheckBox>()
                .filter { it.state }
                .map { it.name }
        }

        val artistName = filters.firstInstanceOrNull<ArtistFilter>()?.state?.trim().orEmpty()
        val parodyName = filters.firstInstanceOrNull<ParodyFilter>()?.state?.trim().orEmpty()
        // The site ANDs repeated tags[], so several names mean "works with all of them":
        // the collab, or the crossover. No name contains a comma or a semicolon.
        // A name that is not in the catalogue leaves the search empty instead of being
        // dropped: dropping it would show the whole catalogue under an active filter.
        val artistIds = namesIn(artistName).map { resolveName(it) ?: return MangasPage(emptyList(), false) }
        val parodyIds = namesIn(parodyName).map { resolveName(it) ?: return MangasPage(emptyList(), false) }

        // A tapped tag arrives as a plain query. Categories and groups have a checkbox to
        // hit, so their names stay title searches; artists and parodies have no checkbox,
        // which makes this the only way a tap on one of them can filter.
        val resolvedQueryId = query
            .takeIf { it.isNotBlank() }
            ?.let { resolveName(it) }

        // The indexes turn ticked names into ids and tell whether a resolved query is a
        // category or group. A plain title search does not pay for them.
        val tagIndexes = if (selectedNames.isNotEmpty() || resolvedQueryId != null) {
            loadTagIndexes()
        } else {
            TagIndexes(emptyList(), emptyList())
        }
        val idByName = buildMap {
            tagIndexes.categories.forEach { put(it.name, it.value) }
            tagIndexes.groups.forEach { put(it.name, it.value) }
        }
        val selectedTags = selectedNames.mapNotNull { idByName[it] }

        // Categories and groups already have a checkbox, and picking it is what their chip
        // does, so a query naming one stays a title search. Only names without a checkbox
        // (artists, parodies) need the query itself resolved.
        val queryTagId = resolvedQueryId
            ?.takeIf { !hasTagGroups || !tagIndexes.isCategoryOrGroup(it) }

        // /search accepts the query, tags and sorting together, unlike the listing paths
        val url = "$baseUrl/search/$page".toHttpUrl().newBuilder().apply {
            if (queryTagId != null) {
                addEncodedQueryParameter("tags[]", queryTagId)
            } else if (query.isNotEmpty()) {
                addQueryParameter("query", query)
            }
            selectedTags.forEach { addEncodedQueryParameter("tags[]", it) }
            artistIds.forEach { addEncodedQueryParameter("tags[]", it) }
            parodyIds.forEach { addEncodedQueryParameter("tags[]", it) }
            sortFilter?.toUriPart()?.takeIf(String::isNotEmpty)?.let {
                addQueryParameter("sorting", it)
            }
        }.build()

        return parseComicListing(url)
    }

    /** Splits a name field into the names it holds; no artist or parody name contains a separator. */
    private fun namesIn(raw: String): List<String> = raw.split(',', ';').map(String::trim).filter(String::isNotEmpty)

    /**
     * Resolves an exact tag name to its id, or null when the catalogue has no such name.
     *
     * tags[] only accepts ids, so this conversion is what "sent as tags" needs. It checks
     * nothing else on purpose: no kind, no suggestions, no message. An unresolved name
     * leaves the search empty rather than being dropped, because dropping it would show
     * everything under a filter the user believes is active.
     */
    private suspend fun resolveName(name: String): String? {
        if (name.length < MIN_TAG_QUERY_LENGTH) return null
        return searchTags(name)
            ?.firstOrNull { it.text.equals(name, ignoreCase = true) }
            ?.id
            ?.toString()
    }

    /** The site's autocomplete; null when the lookup itself failed (offline, rate limit). */
    private suspend fun searchTags(term: String): List<TagOption>? = try {
        val url = "$baseUrl/tags".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .build()
        client.get(url, Fetch.XHR).parseAs<List<TagOption>>()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun loadTagIndexes(): TagIndexes {
        indexes?.let { return it }
        return try {
            fetchTagIndexes().also { indexes = it }
        } catch (_: Exception) {
            // A failed index fetch must not take the search down with it: without the
            // indexes every tag name still resolves, only the ticked boxes lose their ids.
            TagIndexes(emptyList(), emptyList())
        }
    }

    private suspend fun fetchTagIndexes(): TagIndexes {
        val categories = client.get("$baseUrl/tag/category", Fetch.DOCUMENT).asJsoup()
            .select("div.catagory-inner a[href*='/gallery/category/']")
            .mapNotNull { el ->
                val id = el.attr("href").substringAfterLast('/')
                val name = el.selectFirst("h2")?.text()?.trim()
                if (id.isNotEmpty() && !name.isNullOrEmpty()) NamedTag(name, id) else null
            }

        val groups = client.get("$baseUrl/tag/group", Fetch.DOCUMENT).asJsoup()
            .select("#myList a.listNavItem")
            .mapNotNull { el ->
                val id = el.attr("href").substringAfterLast('/')
                val name = el.text().replace(TAG_COUNT_REGEX, "").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) NamedTag(name, id) else null
            }

        return TagIndexes(categories, groups).also { indexes = it }
    }

    // ============================== Filters =================================

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement {
        // Throws on failure so KeiSource retries instead of caching an empty list
        val data = fetchTagIndexes()
        return FilterData(data.categories, data.groups).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val parsed = data?.parseAs<FilterData>()
            ?: indexes?.let { FilterData(it.categories, it.groups) }
        if (parsed != null) {
            indexes = TagIndexes(parsed.categories, parsed.groups)
        }

        return FilterList(
            buildList {
                add(SortFilter())

                if (parsed != null && parsed.categories.isNotEmpty()) {
                    add(Filter.Separator())
                    add(TagCheckBoxGroup(CATEGORY_GROUP, parsed.categories))
                }
                if (parsed != null && parsed.groups.isNotEmpty()) {
                    add(Filter.Separator())
                    add(TagCheckBoxGroup(GROUP_GROUP, parsed.groups))
                }

                add(Filter.Separator())
                add(ArtistFilter())
                add(ParodyFilter())
            },
        )
    }

    // =========================== Comic Listing ==============================

    private suspend fun parseComicListing(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val mangas = document.select("li.item:not(.image-block) .comic-inner a").map { el ->
            SManga.create().apply {
                setUrlWithoutDomain(el.absUrl("href"))
                title = el.select("h2.comic-name").text()
                thumbnail_url = el.select("img").first()?.absUrl("src")?.encodeSpaces()
            }
        }

        val hasNextPage = document.selectFirst("li.next a") != null
        return MangasPage(mangas, hasNextPage)
    }

    // =========================== Manga Details ==============================

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // KeiSource guarantees at least one of the flags is set. Both kinds of data live
        // on the same page, so one request serves either of them.
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val descriptionDiv = document.selectFirst("div.comic-description")

        val updatedManga = if (fetchDetails) {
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

            val author = artists.joinToString(", ").ifEmpty { null }

            manga.apply {
                title = descriptionDiv?.selectFirst("h1")?.text() ?: title
                thumbnail_url = document.selectFirst("div.comic-cover img")?.absUrl("src")?.encodeSpaces()
                this.author = author
                this.artist = author
                // Every name the site lists stays tappable: upstream showed artists,
                // the fields work added parodies, and dropping either removes a chip the
                // site itself offers.
                genre = (categories + artists + groups + parodies).joinToString(", ")
                status = SManga.COMPLETED
                description = pagesText?.takeIf(String::isNotBlank)
            }
        } else {
            manga
        }

        // Rebuilt only when the caller asked for chapters; otherwise the existing list is
        // returned as is, which the SMangaUpdate contract allows.
        val updatedChapters = if (fetchChapters) {
            // Extract comic ID from the "Back to gallery" / first page link on the page
            val firstPageHref = document.selectFirst("div.comic-cover a")?.absUrl("href")

            if (firstPageHref == null) {
                emptyList()
            } else {
                // href = "https://myhentaicomics.com/gallery/show/59109/1"
                val comicId = firstPageHref
                    .substringAfter("/gallery/show/")
                    .substringBefore("/")

                listOf(
                    SChapter.create().apply {
                        url = "/gallery/show/$comicId/1"
                        name = "Chapter 1"
                        chapter_number = 1f
                        date_upload = 0L
                    },
                )
            }
        } else {
            chapters
        }

        return SMangaUpdate(updatedManga, updatedChapters)
    }

    /**
     * Lets a pasted site URL work from the search box, which otherwise treats the text as
     * a query. Series pages and reader pages both point at the same work, so both are
     * accepted and the series page is the canonical [SManga.url].
     */
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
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

        return SManga.create().apply {
            setUrlWithoutDomain(canonicalUrl)
            this.title = title
            thumbnail_url = document.selectFirst("div.comic-cover img")?.absUrl("src")?.encodeSpaces()
        }
    }

    // ============================== Page List ===============================

    /**
     * Only the page numbers are produced here; each image URL is looked up when the reader
     * asks for it.
     *
     * A chapter cannot be rebuilt from one naming rule: the same work mixes stills and
     * animations, so page 3 can be "003.jpg" while page 4 is "004.gif" or "004.webp", with
     * prefixes such as "012_001.gif" or "1_001.jpg" on top. Guessing the extension of pages
     * that were not read produces 404s, so the site's own reader page is asked instead.
     */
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

    // ============================== Helpers =================================

    private fun String.encodeSpaces(): String = replace(" ", "%20")

    private class TagIndexes(
        val categories: List<NamedTag>,
        val groups: List<NamedTag>,
    ) {
        private val categoryIds = categories.mapTo(HashSet()) { it.value }
        private val groupIds = groups.mapTo(HashSet()) { it.value }
        fun isCategoryOrGroup(id: String): Boolean = id in categoryIds || id in groupIds
    }

    companion object {
        private val TAG_COUNT_REGEX = Regex("""\s*\(\d+\)$""")

        private const val CATEGORY_GROUP = "Categories"
        private const val GROUP_GROUP = "Groups"

        /** Two, not the picker's three: the endpoint matches shorter names, and the
         * catalogue has artists called "Fu", "IT" and the like. */
        private const val MIN_TAG_QUERY_LENGTH = 2

        /** Shorter typos have too many neighbours for a suggestion to be a guess worth making. */
        private const val MIN_SUGGESTION_LENGTH = 3

        private const val MAX_SUGGESTIONS = 3

        private const val MAX_FUZZY_RATIO = 0.34
    }
}

private const val LOG_TAG = "MyHentaiComics"
