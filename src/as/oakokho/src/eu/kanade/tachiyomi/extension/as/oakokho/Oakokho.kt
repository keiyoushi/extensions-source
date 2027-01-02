@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.oakokho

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
import keiyoushi.utils.escapeMarkdown
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.io.IOException

@Source
abstract class Oakokho : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override fun getHomeUrl(): String = "$baseUrl/browse/"

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        FilterSelect("Category", "category", CATEGORIES),
        FilterSelect("Type", "type", TYPES),
        FilterSelect("Sort By", "sort", SORTS),
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchBrowse(
        page = page,
        sort = "popular",
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchBrowse(
        page = page,
        sort = "recent",
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var category = ""
        var type = ""
        var sort = "recent"

        filters.filterIsInstance<FilterSelect>().forEach { filter ->
            when (filter.param) {
                "category" -> category = filter.selectedValue
                "type" -> type = filter.selectedValue
                "sort" -> sort = filter.selectedValue
            }
        }

        return fetchBrowse(
            page = page,
            query = query.trim(),
            category = category,
            type = type,
            sort = sort,
        )
    }

    private suspend fun fetchBrowse(
        page: Int,
        query: String = "",
        category: String = "",
        type: String = "",
        sort: String = "recent",
    ): MangasPage {
        val url = "$baseUrl/browse/".toHttpUrl().newBuilder()
            .apply {
                if (query.isNotEmpty()) addQueryParameter("q", query)
                if (category.isNotEmpty()) addQueryParameter("category", category)
                if (type.isNotEmpty()) addQueryParameter("type", type)
                if (sort.isNotEmpty()) addQueryParameter("sort", sort)
                if (page > 1) addQueryParameter("page", page.toString())
            }
            .build()

        val doc = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseBrowse(doc)
    }

    private fun parseBrowse(doc: Document): MangasPage {
        val mangas = doc.select("a.book-card").mapNotNull { card ->
            val href = card.attr("href")
            val code = href.substringAfter("code=", "").substringBefore("&").takeIf(String::isNotBlank)
                ?: return@mapNotNull null

            val title = card.selectFirst("h3")?.text()?.takeIf(String::isNotBlank)
                ?: card.selectFirst(".book-title-en")?.text()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null

            val author = card.selectFirst(".book-author")?.text()?.takeIf(String::isNotBlank)
            val category = card.selectFirst(".category-badge")?.text()?.takeIf(String::isNotBlank)
            val cover = card.selectFirst(".book-cover img")?.absUrl("src")?.takeIf(String::isNotBlank)

            SManga(
                url = code,
                title = title,
                author = author,
                genres = listOfNotNull(category),
                thumbnailUrl = cover,
            )
        }

        val hasNextPage = doc.select("nav.pagination a.page-btn").any {
            it.text().contains("Next", ignoreCase = true)
        }

        return MangasPage(mangas = mangas, hasNextPage = hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val code = url.queryParameter("code")?.takeIf(String::isNotBlank) ?: return null
        return SManga(url = code, title = code)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val response = client.get("$baseUrl/book/?code=${manga.url}", Fetch.DOCUMENT)
        val isLoginRedirect = response.request.url.host.startsWith("auth.")
        val doc = response.asJsoup()

        return SMangaUpdate(
            manga = {
                if (isLoginRedirect) {
                    throw IOException("Log in via WebView to read this book.")
                }
                val title = doc.selectFirst("h1")?.text()?.takeIf(String::isNotBlank) ?: manga.title
                val description = doc.selectFirst("meta[name=description]")?.attr("content")
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                    ?.escapeMarkdown()
                    ?: manga.description
                SManga(
                    url = manga.url,
                    title = title,
                    author = manga.author,
                    description = description,
                    genres = manga.genres,
                    status = SManga.Status.COMPLETED,
                    updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
                    thumbnailUrl = manga.thumbnailUrl,
                )
            },
            chapters = {
                val access = if (isLoginRedirect) {
                    SChapter.ContentAccess.Locked
                } else {
                    SChapter.ContentAccess.Open
                }
                listOf(
                    SChapter(
                        url = manga.url,
                        name = "Read Book",
                        number = 1.0,
                        contentAccess = access,
                    ),
                )
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val response = client.get("$baseUrl/book/?code=${chapter.url}", Fetch.DOCUMENT)
        if (response.request.url.host.startsWith("auth.")) {
            throw IOException("Log in via WebView to read this book.")
        }

        val html = response.body.string()
        val pagePaths = PAGE_PATH_REGEX.findAll(html)
            .map { it.value }
            .distinct()
            .toList()

        if (pagePaths.isEmpty()) {
            return emptyList()
        }

        return pagePaths.mapIndexed { index, path ->
            Page(index = index, imageUrl = "$baseUrl$path")
        }
    }

    companion object {
        private val PAGE_PATH_REGEX = Regex("""/uploads/books-(?:dynamic|static)/\d+/page_\d+\.(?:png|jpe?g|webp)""")

        private val CATEGORIES = listOf(
            "All Books" to "",
            "শিশু সাহিত্য" to "children-books",
            "লোককথা" to "folk-tales",
            "শিক্ষামূলক" to "educational",
            "অসম আৰু অসমীয়া" to "assam",
            "সাধুকথা" to "story",
            "অনান্য" to "others",
            "কবিতা আৰু পদ্য" to "poetry",
            "সাধাৰণজ্ঞান" to "general-knowledge",
            "কাল্পনিক" to "fiction",
            "ইতিহাস" to "history",
            "বিজ্ঞান আৰু প্ৰযুক্তি" to "science-and-technology",
            "কমিক্‌ছ" to "comics",
            "ভাষা আৰু ব্যাকৰণ" to "language-and-grammar",
        )

        private val TYPES = listOf(
            "All" to "",
            "Dynamic" to "dynamic",
            "Static" to "static",
        )

        private val SORTS = listOf(
            "Recent" to "recent",
            "Popular" to "popular",
            "Title" to "title",
        )
    }
}
