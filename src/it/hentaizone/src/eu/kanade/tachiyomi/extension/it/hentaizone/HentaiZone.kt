package eu.kanade.tachiyomi.extension.it.hentaizone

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

/**
 * Hentai Zone is a WordPress site. Lists come from the WordPress REST API, which
 * supports AND/exclusion on categories and tags; "Popolari" comes from the HTML
 * archive ordered by comment count, the only popularity signal the site exposes.
 *
 * Premium posts are served by the site only to a logged-in Patreon subscriber.
 * The app shares the WebView cookies with this source, so logging in through
 * the WebView is enough; nothing here bypasses the site's own access check.
 */
@Source
abstract class HentaiZone : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(permits = 2, period = 1.seconds)

    override fun getHomeUrl(): String = "$baseUrl/hentai-manga/"

    override suspend fun getPopularMangaList(page: Int): MangasPage = popularListing(page, Query())

    override suspend fun getLatestMangaList(page: Int): MangasPage = apiListing(page, Query(sort = SortMode.DATE))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()
        val categories = filters.firstInstanceOrNull<CategoryGroup>()?.state.orEmpty()
        val tags = filters.firstInstanceOrNull<TagGroup>()?.state.orEmpty()
        val search = Query(
            text = query.trim(),
            sort = sort?.mode ?: SortMode.POPULAR,
            ascending = sort?.ascending ?: false,
            section = filters.firstInstanceOrNull<SectionFilter>()?.section ?: SECTIONS[0],
            access = filters.firstInstanceOrNull<AccessFilter>()?.access ?: Access.ALL,
            includedCategories = categories.filter { it.state == Filter.TriState.STATE_INCLUDE },
            excludedCategories = categories.filter { it.state == Filter.TriState.STATE_EXCLUDE },
            includedTags = tags.filter { it.state == Filter.TriState.STATE_INCLUDE },
            excludedTags = tags.filter { it.state == Filter.TriState.STATE_EXCLUDE },
        )
        return if (search.sort == SortMode.POPULAR) popularListing(page, search) else apiListing(page, search)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.singleOrNull { it.isNotEmpty() } ?: return null
        val post = fetchPost(slug) ?: return null
        return post.takeIf { isAllowed(it.classList, it.plainTitle) }?.toSManga()
    }

    private suspend fun apiListing(page: Int, query: Query): MangasPage {
        val includedCategories = buildList {
            query.section.id?.let { add(it) }
            addAll(query.includedCategories.map { it.id })
            if (query.access == Access.PREMIUM) add(PREMIUM_CATEGORY_ID)
        }
        val excludedCategories = buildList {
            addAll(BLOCKED_CATEGORIES.keys)
            addAll(NON_READING_CATEGORIES.keys)
            addAll(query.excludedCategories.map { it.id })
            if (query.access == Access.FREE) add(PREMIUM_CATEGORY_ID)
        }
        val excludedTags = BLOCKED_TAGS.keys + query.excludedTags.map { it.id }
        val orderBy = when {
            query.sort == SortMode.RELEVANCE && query.text.isEmpty() -> "date"
            else -> query.sort.apiOrderBy ?: "date"
        }

        val url = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("per_page", API_PAGE_SIZE.toString())
            if (includedCategories.isNotEmpty()) {
                addQueryParameter("categories[terms]", includedCategories.joinToString(","))
                addQueryParameter("categories[operator]", "AND")
            }
            addQueryParameter("categories_exclude", excludedCategories.joinToString(","))
            if (query.includedTags.isNotEmpty()) {
                addQueryParameter("tags[terms]", query.includedTags.joinToString(",") { it.id.toString() })
                addQueryParameter("tags[operator]", "AND")
            }
            addQueryParameter("tags_exclude", excludedTags.joinToString(","))
            if (query.text.isNotEmpty()) addQueryParameter("search", query.text)
            addQueryParameter("orderby", orderBy)
            addQueryParameter("order", if (query.ascending) "asc" else "desc")
            addQueryParameter("_embed", "wp:featuredmedia")
            addQueryParameter("_fields", LIST_FIELDS)
        }.build()

        val response = client.get(url, Fetch.XHR)
        val totalPages = response.header("X-WP-TotalPages")?.toIntOrNull() ?: 0
        val mangas = response.parseAs<List<PostDto>>()
            .filter { isAllowed(it.classList, it.plainTitle) }
            .map { it.toSManga() }
        return MangasPage(mangas, page < totalPages)
    }

    private suspend fun popularListing(page: Int, query: Query): MangasPage {
        val doc = client.get(popularUrl(page, query), Fetch.DOCUMENT).asJsoup()
        // The archive only gives the order: its cards no longer carry the post's
        // categories and tags, which the checks below need, so posts come from the API.
        val ids = doc.select(CARD_SELECTOR).mapNotNull { card ->
            card.classNames().firstNotNullOfOrNull { POST_ID_CLASS.matchEntire(it)?.groupValues?.get(1) }
        }.distinct()
        val mangas = fetchPosts(ids)
            .filter { it.isAllowedFor(query) }
            .map { it.toSManga() }
        return MangasPage(mangas, hasNextArchivePage(doc, page))
    }

    private suspend fun fetchPosts(ids: List<String>): List<PostDto> {
        if (ids.isEmpty()) return emptyList()
        val url = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("include", ids.joinToString(","))
            .addQueryParameter("orderby", "include")
            .addQueryParameter("per_page", ids.size.toString())
            .addQueryParameter("_embed", "wp:featuredmedia")
            .addQueryParameter("_fields", LIST_FIELDS)
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<PostDto>>()
    }

    private fun popularUrl(archivePage: Int, query: Query): HttpUrl {
        val categories = buildList {
            query.section.slug?.let { add(it) }
            addAll(query.includedCategories.map { it.slug })
            if (query.access == Access.PREMIUM) add(PREMIUM_CATEGORY_SLUG)
        }
        return baseUrl.toHttpUrl().newBuilder().apply {
            // Only category archives use the Elementor cards with covers, so
            // "all" is the three sections joined with OR.
            val categoryName = categories.ifEmpty { null }?.joinToString("+")
                ?: SECTIONS.mapNotNull { it.slug }.joinToString(",")
            addQueryParameter("category_name", categoryName)
            if (query.includedTags.isNotEmpty()) {
                addQueryParameter("tag", query.includedTags.joinToString("+") { it.slug })
            }
            if (query.text.isNotEmpty()) addQueryParameter("s", query.text)
            addQueryParameter("orderby", "comment_count")
            addQueryParameter("order", if (query.ascending) "asc" else "desc")
            if (archivePage > 1) addQueryParameter("paged", archivePage.toString())
        }.build()
    }

    private fun hasNextArchivePage(doc: Document, archivePage: Int): Boolean {
        val lastPage = doc.select("a.page-numbers[href]").maxOfOrNull { link ->
            val href = link.attr("href")
            (ARCHIVE_PAGE.find(href) ?: ARCHIVE_PAGED.find(href))?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
        return if (lastPage == null) {
            doc.select(CARD_SELECTOR).size >= ARCHIVE_PAGE_SIZE
        } else {
            lastPage > archivePage
        }
    }

    private fun PostDto.isAllowedFor(query: Query): Boolean {
        if (!isAllowed(classList, plainTitle)) return false
        val premium = "category-$PREMIUM_CATEGORY_SLUG" in classList
        if (query.access == Access.FREE && premium) return false
        if (query.access == Access.PREMIUM && !premium) return false
        if (query.excludedCategories.any { "category-${it.slug}" in classList }) return false
        return query.excludedTags.none { "tag-${it.slug}" in classList }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.trim('/')
        val post = fetchPost(slug, details = true) ?: throw IOException("Titolo non trovato su Hentai Zone.")
        if (!isAllowed(post.classList, post.plainTitle)) {
            throw IOException("Questo titolo è escluso dall'estensione.")
        }
        val premium = "category-$PREMIUM_CATEGORY_SLUG" in post.classList
        // The post page is only needed for the chapter list.
        val series = if (fetchChapters) seriesChapters(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup(), post) else null

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    manga.apply {
                        title = post.plainTitle
                        post.thumbnail?.let { thumbnailUrl = it }
                        genres = post.terms
                            .filter { it.slug !in HIDDEN_GENRES }
                            .map { it.plainName }
                        description = listOfNotNull(
                            post.contentText.takeIf { it.length >= MIN_DESCRIPTION },
                            PREMIUM_DESCRIPTION.takeIf { premium },
                        ).joinToString("\n\n").ifEmpty { null }
                        status = SManga.Status.COMPLETED
                    }
                }
                if (series != null) {
                    // A series gets new chapters; a one-shot never changes.
                    manga.updateStrategy = if (series.isEmpty()) UpdateStrategy.ONLY_FETCH_ONCE else UpdateStrategy.ALWAYS_UPDATE
                }
                manga
            },
            chapters = {
                series?.ifEmpty {
                    listOf(
                        SChapter.create().apply {
                            url = "/${post.slug}/"
                            name = if (premium) "Capitolo unico (Premium)" else "Capitolo unico"
                            chapterNumber = 1f
                            dateUpload = post.uploadDate
                        },
                    )
                } ?: chapters
            },
        )
    }

    private fun galleryImages(doc: Document): List<String> = doc.select("div.gff-gallery[data-images]")
        .flatMap { it.attr("data-images").parseAs<List<GalleryImageDto>>() }
        .map { it.src.toHttpUrl().toString() }
        .distinct()

    // Each chapter of a series is its own post; the post page lists them all.
    private fun seriesChapters(page: Document, post: PostDto): List<SChapter> {
        val links = page.select("ul.hzc-list a[href]")
        if (links.size < 2) return emptyList()
        return links.mapNotNull { link ->
            val chapterSlug = link.absUrl("href").toHttpUrlOrNull()?.pathSegments?.singleOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null
            SChapter.create().apply {
                url = "/$chapterSlug/"
                name = link.text()
                chapterNumber = CHAPTER_NUMBER.find(name)?.groupValues?.get(1)?.toFloatOrNull() ?: -1f
                if (chapterSlug == post.slug) dateUpload = post.uploadDate
            }
        }.distinctBy { it.url }.asReversed()
    }

    private suspend fun fetchPost(slug: String, details: Boolean = false): PostDto? {
        val url = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("slug", slug)
            .addQueryParameter("_embed", if (details) "wp:featuredmedia,wp:term" else "wp:featuredmedia")
            .addQueryParameter("_fields", if (details) DETAIL_FIELDS else LIST_FIELDS)
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<PostDto>>().firstOrNull()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Never reuse a cached copy: after logging in, the same URL must be read again.
        val doc = client.get(getChapterUrl(chapter), Fetch.DOCUMENT, CacheControl.FORCE_NETWORK).asJsoup()

        val images = galleryImages(doc)
        if (images.isNotEmpty()) {
            return images.mapIndexed { index, image -> Page(index, imageUrl = image) }
        }

        val premium = doc.selectFirst("a[href*=patreon.com/checkout]") != null
        val loggedIn = doc.body().hasClass("logged-in") || doc.selectFirst("a[href*=ps_oauth_start]") == null
        when {
            premium && !loggedIn -> throw IOException(LOGIN_REQUIRED)
            premium -> throw IOException(SUBSCRIPTION_REQUIRED)
            else -> return emptyList()
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val categories = client.get(termsUrl("categories", 1), Fetch.XHR).parseAs<List<TermDto>>()
        val tags = buildList {
            for (page in 1..TAG_PAGES) {
                val batch = client.get(termsUrl("tags", page), Fetch.XHR).parseAs<List<TermDto>>()
                addAll(batch)
                if (batch.size < TERMS_PAGE_SIZE) break
            }
        }
        return FilterDataDto(categories, tags).toJsonElement()
    }

    private fun termsUrl(taxonomy: String, page: Int): HttpUrl = "$baseUrl/wp-json/wp/v2/$taxonomy".toHttpUrl().newBuilder()
        .addQueryParameter("per_page", TERMS_PAGE_SIZE.toString())
        .addQueryParameter("page", page.toString())
        .addQueryParameter("orderby", "count")
        .addQueryParameter("order", "desc")
        .addQueryParameter("hide_empty", "true")
        .addQueryParameter("_fields", "id,slug,name,count")
        .build()

    override fun getFilterList(data: JsonElement?): FilterList {
        val terms = data?.let { runCatching { it.parseAs<FilterDataDto>() }.getOrNull() }
        return FilterList(
            buildList {
                add(SortFilter())
                add(SectionFilter())
                add(AccessFilter())
                if (terms != null) {
                    add(Filter.Separator())
                    add(Filter.Header("Tocca una volta per includere, due volte per escludere"))
                    add(CategoryGroup(terms.categories.toOptions(CATEGORY_SKIP)))
                    add(TagGroup(terms.tags.filter { it.count >= MIN_TAG_COUNT }.toOptions(BLOCKED_TAGS.values.toSet())))
                }
                add(Filter.Separator())
                add(Filter.Header("Popolari = più commentati. I contenuti con minori sono sempre esclusi."))
            },
        )
    }

    private fun List<TermDto>.toOptions(skip: Set<String>): List<TermOption> = this
        .filter { it.slug !in skip && !BLOCKED_TEXT.containsMatchIn(it.slug) }
        .sortedBy { it.plainName.lowercase(Locale.ITALIAN) }
        .map { TermOption(it.plainName, it.id, it.slug) }

    private fun isAllowed(classes: Collection<String>, title: String): Boolean = classes.none { it in BLOCKED_CLASSES } && !BLOCKED_TEXT.containsMatchIn(title)

    private class Query(
        val text: String = "",
        val sort: SortMode = SortMode.POPULAR,
        val ascending: Boolean = false,
        val section: Section = SECTIONS[0],
        val access: Access = Access.ALL,
        val includedCategories: List<TermOption> = emptyList(),
        val excludedCategories: List<TermOption> = emptyList(),
        val includedTags: List<TermOption> = emptyList(),
        val excludedTags: List<TermOption> = emptyList(),
    )

    companion object {
        private const val API_PAGE_SIZE = 24
        private const val ARCHIVE_PAGE_SIZE = 12
        private const val TERMS_PAGE_SIZE = 100
        private const val TAG_PAGES = 3
        private const val MIN_TAG_COUNT = 5

        private const val LIST_FIELDS = "id,slug,title,date_gmt,class_list,_links.wp:featuredmedia,_embedded"
        private const val DETAIL_FIELDS = "id,slug,title,date_gmt,class_list,content,_links.wp:featuredmedia,_links.wp:term,_embedded"
        private const val MIN_DESCRIPTION = 20

        private val CHAPTER_NUMBER = Regex("""(\d+(?:[.,]\d+)?)""")

        private const val CARD_SELECTOR = "article.elementor-post, article.type-post"
        private val ARCHIVE_PAGE = Regex("""/page/(\d+)""")
        private val ARCHIVE_PAGED = Regex("""[?&]paged=(\d+)""")
        private val POST_ID_CLASS = Regex("""post-(\d+)""")

        private val BLOCKED_CLASSES: Set<String> =
            BLOCKED_CATEGORIES.values.map { "category-$it" }.toSet() +
                NON_READING_CATEGORIES.values.map { "category-$it" } +
                BLOCKED_TAGS.values.map { "tag-$it" }

        private val CATEGORY_SKIP: Set<String> =
            SECTIONS.mapNotNull { it.slug }.toSet() +
                PREMIUM_CATEGORY_SLUG +
                BLOCKED_CATEGORIES.values +
                NON_READING_CATEGORIES.values

        private val HIDDEN_GENRES = setOf("italiano", PREMIUM_CATEGORY_SLUG)

        private const val PREMIUM_DESCRIPTION =
            "Titolo Premium: il sito mostra le pagine solo agli abbonati Patreon che hanno effettuato l'accesso. " +
                "Per accedere apri la WebView (icona del mappamondo), tocca «Entra con Patreon» e completa il login."

        private const val LOGIN_REQUIRED =
            "Titolo Premium: serve l'accesso. Apri la WebView, tocca «Entra con Patreon», " +
                "completa il login, torna indietro e riprova."

        private const val SUBSCRIPTION_REQUIRED =
            "Hai effettuato l'accesso, ma il sito non mostra le pagine di questo titolo Premium. " +
                "Controlla che l'abbonamento Patreon sia attivo e collegato a Hentai Zone."
    }
}
