package eu.kanade.tachiyomi.extension.uk.mangashelter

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
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.math.ceil

@Source
abstract class MangaShelter : KeiSource() {

    override val supportsLatest: Boolean = false

    override suspend fun getPopularMangaList(page: Int): MangasPage = geCatalog(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = geCatalog(page, query, filters)

    private fun getSlug(segment: String) = baseUrl.toHttpUrl().resolve(segment)!!.pathSegments[1]

    private suspend fun geCatalog(page: Int, query: String? = null, filters: FilterList? = null): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("library/")

            filters?.forEach { filter ->
                when (filter) {
                    is GenresFilter -> {
                        filter.included?.forEach { addEncodedQueryParameter("category", it) }
                        filter.excluded?.forEach { addEncodedQueryParameter("exclude_category", it) }
                    }
                    is TypeFilter -> filter.selected?.let { addQueryParameter("manga_type", it) }
                    is AuthorFilter -> filter.selected?.let { addEncodedQueryParameter("author", it) }
                    is TranslatorFilter -> filter.selected?.let { addEncodedQueryParameter("translated_author", it) }
                    else -> {}
                }
            }

            if (!query.isNullOrBlank()) addQueryParameter("q", query)
            addQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val manga = document.select(".manga-grid a").map { element ->
            SManga(
                url = getSlug(element.attr("href")),
                title = element.selectFirst("h3")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst(".pagination .step-links a:last-of-type:contains(>>)") != null
        return MangasPage(manga, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.getOrNull(0) != "manga") return null

        val slug = when (url.pathSegments.getOrNull(1)) {
            "read" -> url.pathSegments.getOrNull(2)
            else -> url.pathSegments.getOrNull(1)
        }?.takeIf { it.isNotEmpty() } ?: return null

        return getMangaUpdate(SManga(title = "", url = slug), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val newManga = SManga(
            url = manga.url,
            title = document.selectFirst(".manga-info .manga-title")!!.text(),
            thumbnailUrl = document.selectFirst(".preview-image img")?.attr("abs:src"),
            description = document.selectFirst(".manga-info .description-section p")?.text()?.escapeMarkdown(),
            genres = document.select(".manga-info p:contains(Жанри) a").map { it.text() }.sortedBy { it.lowercase() },
            stats = SManga.Stats(views = document.selectFirst(".manga-info p:contains(Переглядів) span")?.text()?.toLongOrNull()),
            author = document.selectFirst(".manga-info .preview-links[itemprop=author] a")?.text(),
            status = when (document.selectFirst(".manga-info p:contains(Статус) span")?.text()) {
                "В процесі" -> SManga.Status.ONGOING
                "Завершено" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            contentRating = SManga.ContentRating.Mature,
            extraInfo = listOf(
                // Rating = likes minus dislikes
                SManga.ExtraInfo(
                    "Рейтинг",
                    buildString {
                        append(document.selectFirst(".manga-info .score-count")?.text() ?: "0")
                        append(document.selectFirst(".manga-info .likes-count")?.text()?.let { " ($it" } ?: " (0")
                        append(document.selectFirst(".manga-info .dislikes-count")?.text()?.let { "|$it)" } ?: "|0)")
                    },
                ),
            ),
        )

        val newChapters = mutableListOf<SChapter>()
        val translator = document.selectFirst(".manga-info p:contains(Переклад) .preview-links[itemprop=translator] a")?.text()

        document.select(".manga-chapters .chapters-list a").forEach { element ->
            newChapters.add(
                SChapter(
                    url = getSlug(element.attr("href")),
                    name = buildString {
                        append(element.ownText())
                        element.selectFirst(".chapter-name")?.text()?.let { append(" $it") }
                    },
                    scanlators = listOfNotNull(translator),
                ),
            )
        }

        if (newChapters.isEmpty()) {
            newChapters.add(
                SChapter(
                    url = manga.url,
                    name = "1 розділ",
                    scanlators = listOfNotNull(translator),
                ),
            )
        }

        return SMangaUpdate(newManga, newChapters.asReversed())
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/manga/read/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = mutableListOf<Page>()
        val url = "$baseUrl/api/manga-pages/${chapter.url}/?offset=0&limit=$PAGES_PAGINATION"

        val data = client.get(url, Fetch.XHR).parseAs<PagesResponse>()

        data.items.forEach { pages.add(it.toPage()) }

        if (data.total > PAGES_PAGINATION) {
            val totalPages = ceil(data.total.toDouble() / PAGES_PAGINATION).toInt().coerceAtLeast(2)
            val extra = coroutineScope {
                (2..totalPages).map { page ->
                    async {
                        val url = "$baseUrl/api/manga-pages/${chapter.url}/?offset=${(page - 1) * PAGES_PAGINATION}&limit=$PAGES_PAGINATION"
                        client.get(url, Fetch.XHR).parseAs<PagesResponse>().items
                    }
                }.awaitAll()
            }.flatten().map { it.toPage() }

            pages.addAll(extra)
        }

        return pages
    }

    override val supportsFilterFetching: Boolean = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/library/", Fetch.XHR).asJsoup()
        return FiltersDto(
            genres = document.select(".catalog-filter-genre-name")
                .map {
                    val text = it.text()
                    text to text.replace(" ", "+")
                },
            authors = document.select(".catalog-filter-select#author option")
                .map { element ->
                    element.text() to element.attr("value").replace(" ", "+")
                },
            translators = document.select(".catalog-filter-select#translate_author option")
                .map { element ->
                    element.text() to element.attr("value").replace(" ", "+")
                },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>()
        filters.add(TypeFilter())
        data?.parseAs<FiltersDto>()?.let {
            if (it.genres.isNotEmpty()) filters.add(GenresFilter(it.genres))
            if (it.authors.isNotEmpty()) filters.add(AuthorFilter(it.authors))
            if (it.translators.isNotEmpty()) filters.add(TranslatorFilter(it.translators))
        }
        return FilterList(filters)
    }

    companion object {
        private const val PAGES_PAGINATION = 10 // - copying site behavior, max = 50
    }
}
