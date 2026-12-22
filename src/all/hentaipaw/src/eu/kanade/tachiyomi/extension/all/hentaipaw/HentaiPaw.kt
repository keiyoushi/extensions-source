package eu.kanade.tachiyomi.extension.all.hentaipaw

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstance
import keiyoushi.utils.toMangaLanguage
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element

@Source
abstract class HentaiPaw : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getListing(searchUrl("", SortOption.POPULAR), page)

    override suspend fun getLatestMangaList(page: Int) = getListing(baseUrl.toHttpUrl(), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getListing(searchUrl(query.trim(), filters.firstInstance<SortFilter>().selected), page)

    private fun searchUrl(keyword: String, sort: SortOption) = "$baseUrl/articles/search".toHttpUrl().newBuilder()
        .addQueryParameter("keyword", keyword)
        .apply { sort.type?.let { addQueryParameter("type", it) } }
        .build()

    private suspend fun getListing(url: HttpUrl, page: Int): MangasPage {
        val document = client.get(url.newBuilder().setQueryParameter("page", page.toString()).build(), Fetch.DOCUMENT).asJsoup()
        // The home page also has a ranking block, whose grid isn't next to a heading
        val mangas = document.select("h1 ~ div.grid > a[href^=\"/articles/\"]").map(::galleryCard)
        return MangasPage(mangas, document.selectFirst("nav[aria-label=pagination] a[aria-label=\"next page\"]") != null)
    }

    private fun galleryCard(card: Element) = SManga.create().apply {
        setUrlWithoutDomain(card.absUrl("href"))
        title = card.selectFirst("div[title]")!!.attr("title")
        thumbnailUrl = card.selectFirst("img")?.absUrl("src")
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host) return MangasPage(emptyList(), false)
        val segments = url.pathSegments
        val isListing = segments[0] in LISTING_PATHS || (segments[0] == "articles" && segments.getOrNull(1) in ARTICLE_LISTINGS)
        return if (isListing) getListing(url, page) else super.getMangasByUrl(url, page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = when (url.pathSegments[0]) {
            "articles" -> url.pathSegments.getOrNull(1)
            "viewer" -> url.queryParameter("articleId")
            else -> null
        }?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        val manga = SManga.create().apply { this.url = "/articles/$id" }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().selectFirst("#article-details")!!
        val tags = details.select("#article-tag-information div:has(> h3)").associate { row ->
            row.selectFirst("h3")!!.text().removeSuffix(":") to row.select("a").map { it.text() }
        }
        val gallery = SManga.create().apply {
            url = manga.url
            title = details.selectFirst("h1")!!.text()
            thumbnailUrl = details.selectFirst("img")?.absUrl("src")
            author = tags["Artists"]?.joinToString()?.ifEmpty { null }
            artist = author
            genres = tags["Tags"].orEmpty()
            description = MarkdownDescription.Builder()
                .field("Language", tags["Language"].orEmpty())
                .field("Category", tags["Category"].orEmpty())
                .build()
            language = tags["Language"].orEmpty().mapNotNull { LANGUAGE_TAGS[it] }.toMangaLanguage()
            extraInfo = listOf(
                SManga.ExtraInfo("Parodies", tags["Parodies"].orEmpty()),
                SManga.ExtraInfo("Characters", tags["Characters"].orEmpty()),
                SManga.ExtraInfo("Groups", tags["Groups"].orEmpty()),
            )
            status = SManga.Status.COMPLETED
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        }
        val chapter = SChapter.create().apply {
            url = "/viewer?articleId=${manga.url.substringAfterLast('/')}&page=1"
            name = "Chapter"
        }
        return SMangaUpdate(gallery, listOf(chapter))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .extractNextJs<Viewer>()!!
        .slides.mapIndexed { index, slide -> Page(index, imageUrl = slide.src) }

    override fun getFilterList(data: JsonElement?) = FilterList(SortFilter())

    companion object {
        private val LISTING_PATHS = setOf("tags", "artists", "parodies", "characters", "groups", "categories")
        private val ARTICLE_LISTINGS = setOf("search", "rank")

        // The site's languages, named in themselves, as BCP 47 tags
        private val LANGUAGE_TAGS = mapOf(
            "日本語" to "ja",
            "English" to "en",
            "中文" to "zh",
            "한국어" to "ko",
            "Español" to "es",
            "Русский" to "ru",
            "Português" to "pt",
            "Français" to "fr",
            "ไทย" to "th",
            "Tiếng Việt" to "vi",
            "Italiano" to "it",
            "Deutsch" to "de",
        )
    }
}
