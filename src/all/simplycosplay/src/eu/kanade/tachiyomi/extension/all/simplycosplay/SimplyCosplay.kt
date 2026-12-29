package eu.kanade.tachiyomi.extension.all.simplycosplay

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class SimplyCosplay : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSetList(setsUrl(page, "most_viewed", null))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSetList(setsUrl(page, null, null))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) {
            val sort = filters.firstInstanceOrNull<SortFilter>()?.selected
            val origin = filters.firstInstanceOrNull<OriginFilter>()?.selected
            return getSetList(setsUrl(page, sort, origin))
        }
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("search")
            addQueryParameter("q", query)
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()
        return getSetList(url)
    }

    // /tags, /series, /characters and /personas list the same cards as /sets
    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) {
            return super.getMangasByUrl(url, page)
        }
        return when (url.pathSegments.firstOrNull()) {
            "series", "characters", "personas", "tags" -> getSetList(
                baseUrl.toHttpUrl().newBuilder()
                    .encodedPath(url.encodedPath)
                    .encodedQuery(url.encodedQuery)
                    .apply { if (page > 1) addQueryParameter("page", page.toString()) }
                    .build(),
            )
            else -> super.getMangasByUrl(url, page)
        }
    }

    private fun setsUrl(page: Int, sort: String?, origin: String?): HttpUrl = baseUrl.toHttpUrl().newBuilder().apply {
        addPathSegment("sets")
        if (!sort.isNullOrEmpty()) addQueryParameter("sort", sort)
        if (!origin.isNullOrEmpty()) addQueryParameter("origin", origin)
        if (page > 1) addQueryParameter("page", page.toString())
    }.build()

    private suspend fun getSetList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            document.select("a.th[href*=\"/sets/\"]").map(::setFromElement),
            document.selectFirst("a[rel=next]") != null,
        )
    }

    private fun setFromElement(element: Element) = SManga(
        url = element.attr("href"),
        title = element.selectFirst("h3")!!.text(),
        author = element.selectFirst(".nm")?.text(),
        thumbnailUrl = element.selectFirst("img")?.largest(),
        contentRating = SManga.ContentRating.Adults,
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        if (url.pathSegments.getOrNull(0) != "sets" || url.pathSegments.size < 2) return null
        return getMangaUpdate(SManga(url = url.encodedPath, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga).toHttpUrl(), Fetch.DOCUMENT).asJsoup()
        val gallery = document.gallery()
        val updated = SManga(
            url = manga.url,
            // The h1 joins the character and the set name with a middle dot; the cards use a colon
            title = document.selectFirst("h1")!!.text().replaceFirst(" \u00B7 ", ": "),
            author = gallery.author?.name,
            description = MarkdownDescription.Builder()
                .description(gallery.description)
                .info("${gallery.image.size} photos")
                .build(),
            thumbnailUrl = gallery.image.firstOrNull(),
            genres = document.select("[data-testid=set-tags] a").map(Element::text),
            extraInfo = buildList {
                document.selectFirst("a[href^=\"/series/\"]")?.text()
                    ?.let { add(SManga.ExtraInfo("Series", it)) }
                document.select("a[href^=\"/characters/\"]").map(Element::text).filter(String::isNotEmpty)
                    .takeIf(List<String>::isNotEmpty)?.let { add(SManga.ExtraInfo("Characters", it)) }
            },
            status = SManga.Status.COMPLETED,
            contentRating = SManga.ContentRating.Adults,
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
        return SMangaUpdate(updated, listOf(SChapter(url = manga.url, name = "Gallery")))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter).toHttpUrl(), Fetch.DOCUMENT).asJsoup()
        .gallery().image.mapIndexed { index, image -> Page(index, imageUrl = image) }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Ignored when searching by text"),
        SortFilter(),
        OriginFilter(),
    )

    private fun Document.gallery(): ImageGallery = select("script[type=\"application/ld+json\"]")
        .first { it.data().contains("\"ImageGallery\"") }
        .data()
        .parseAs()

    // The cover comes in a srcset of "url 480w, url 960w, url 1440w"; take the last, widest one
    private fun Element.largest(): String = attr("srcset").substringAfterLast(',').trim().substringBefore(' ')
}
