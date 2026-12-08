package eu.kanade.tachiyomi.multisrc.hentaithai

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

abstract class HentaiThai : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(LayerInterceptor())

    override suspend fun getPopularMangaList(page: Int): MangasPage = if (page == 1) {
        getMangaList(siteUrl("top-doujin/"))
    } else {
        getMangaList(tagUrl(POPULAR_TAG_ID, page))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(latestUrl(page))

    protected abstract fun latestUrl(page: Int): HttpUrl

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("search/")
                .addQueryParameter("q", query)
                .apply { if (page > 1) addQueryParameter("page", page.toString()) }
                .build()
            return getMangaList(url)
        }
        filters.firstInstanceOrNull<TagFilter>()?.selected?.let { return getMangaList(tagUrl(it, page)) }
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: SortOrder.POPULAR
        sort.rankingPath?.let { path ->
            // Ranking pages use the forum template's cards on both hosts
            val document = client.get(siteUrl(path), Fetch.DOCUMENT).asJsoup()
            return MangasPage(cssCardListParse(document), false)
        }
        return if (sort == SortOrder.LATEST) getLatestMangaList(page) else getPopularMangaList(page)
    }

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val response = client.get(url, Fetch.DOCUMENT)
        // Search redirects a page past its end to an earlier page, which keeps its next link
        if (response.request.url.queryParameter("page") != url.queryParameter("page")) {
            response.close()
            return MangasPage(emptyList(), false)
        }
        val document = response.asJsoup()
        return MangasPage(mangaListParse(document), document.selectFirst(nextPageSelector) != null)
    }

    protected abstract fun mangaListParse(document: Document): List<SManga>

    /** The "older" pagination control while it leads somewhere. */
    protected abstract val nextPageSelector: String

    /** Listing of tag [tagId], page [page]. */
    protected abstract fun tagUrl(tagId: String, page: Int): HttpUrl

    /** Cards whose covers are per-card CSS backgrounds: the text layer first, the clean page under it. */
    protected fun cssCardListParse(document: Document): List<SManga> {
        val covers = document.select("style").flatMap { COVER_REGEX.findAll(it.data()) }.associate { match ->
            val (postClass, first, second) = match.destructured
            postClass to if (second.isEmpty()) first else layeredImageUrl(second, first)
        }
        return document.select("a.col-6:has(.doujin_post)").map { card ->
            SManga(
                url = mangaUrl(card.attr("abs:href")),
                title = card.selectFirst(".doujin_frame_h")!!.text(),
                thumbnailUrl = card.selectFirst(".doujin_post")!!.classNames().firstNotNullOfOrNull { covers[it] },
            )
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = galleryId(url) ?: return null
        val mangaUrl = "t$id"
        val document = client.get(siteUrl(mangaUrl), Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            mangaDetailsParse(document, manga.url),
            listOf(SChapter(url = manga.url, name = "Oneshot")),
        )
    }

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        val title = detailsTitle(document)
        val details = document.selectFirst(detailsSelector)!!
        val byCategory = details.select("a[href^=/tag-]").map(::tagLabel).groupBy({ it.first }, { it.second })
        val artists = byCategory[ARTIST]?.joinToString()
        val groups = byCategory[GROUP]?.joinToString()
        return SManga(
            url = url,
            title = title,
            author = artists ?: groups,
            artist = artists,
            thumbnailUrl = document.selectFirst(pageSelector)?.imageUrl(),
            description = MarkdownDescription.Builder()
                .description(details.selectFirst("p.card-text"))
                .altTitles(listOfNotNull(detailsAltTitle(document, title)))
                .build(),
            genre = (byCategory - ARTIST - GROUP).values.flatten().joinToString().ifEmpty { null },
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
    }

    /** The block with the title, tags and synopsis, not the sidebar. */
    protected abstract val detailsSelector: String

    protected abstract fun detailsTitle(document: Document): String

    protected abstract fun detailsAltTitle(document: Document, title: String): String?

    /** Category (`Artist`, `Group`, `Tag`, ...; null when the template shows none) and name of a details tag link. */
    protected open fun tagLabel(tag: Element): Pair<String?, String> = null to tag.text()

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = relatedMangaParse(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())

    /** The gallery page's suggested galleries. */
    protected abstract fun relatedMangaParse(document: Document): List<SManga>

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(pageSelector)
        .mapIndexed { index, img -> Page(index, imageUrl = img.imageUrl()) }

    /** The page images: plain or with a `data-layer` text layer, without the site's help images. */
    protected abstract val pageSelector: String

    private fun Element.imageUrl(): String = layeredImageUrl(attr("abs:src"), attrOrNull("abs:data-layer"))

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get(siteUrl("top-tag/"), Fetch.DOCUMENT).asJsoup()
        .select("a[href^=/tag-]")
        .mapNotNull { link -> TAG_PATH_REGEX.matchEntire(link.attr("href"))?.let { link.text() to it.groupValues[1] } }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            data?.parseAs<List<Pair<String, String>>>()?.let(::TagFilter),
        ),
    )

    /** [base] with the transparent [layer] that [LayerInterceptor] draws over it; [base] as is without a layer. */
    protected fun layeredImageUrl(base: String, layer: String?): String = if (layer == null) {
        base
    } else {
        base.toHttpUrl().newBuilder().fragment(layer).build().toString()
    }

    /** Stored manga url (`t<id>`) of a gallery link: `/t<id>` or the forum's `/forum/index.php?topic=<id>.0`. */
    protected fun mangaUrl(link: String): String = "t${galleryId(link.toHttpUrl())!!}"

    private fun galleryId(url: HttpUrl): Int? {
        GALLERY_PATH_REGEX.matchEntire(url.encodedPath)?.let { return it.groupValues[1].toIntOrNull() }
        if (url.encodedPath != "/forum/index.php") return null
        return url.queryParameter("topic")?.let { TOPIC_REGEX.matchEntire(it) }?.groupValues?.get(1)?.toIntOrNull()
    }

    override fun getMangaUrl(manga: SManga): String = siteUrl(manga.url).toString()

    override fun getChapterUrl(chapter: SChapter): String = siteUrl(chapter.url).toString()

    private fun siteUrl(path: String): HttpUrl = baseUrl.toHttpUrl().newBuilder().addPathSegments(path).build()

    companion object {
        /** The site's "Popular" tag, whose first page is `/top-doujin/`. */
        private const val POPULAR_TAG_ID = "3"
        private const val ARTIST = "Artist"
        private const val GROUP = "Group"
        private val GALLERY_PATH_REGEX = Regex("""/t(\d+)""")
        private val TAG_PATH_REGEX = Regex("""/tag-(\d+)""")
        private val TOPIC_REGEX = Regex("""(\d+)\.\d+""")

        // `:hover` rules don't match: the brace must follow the class
        private val COVER_REGEX = Regex("""\.(post_\w+)\s*\{\s*background-image:\s*url\('([^']+)'\)(?:,\s*url\('([^']+)'\))?""")
    }
}
