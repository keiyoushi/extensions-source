package eu.kanade.tachiyomi.extension.pt.bryaoi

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
import keiyoushi.utils.comicTypeLanguage
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class BRYaoi : KeiSource() {

    override val supportsLatest = false

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/yaoi/page/$page".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("cat", "-$NOVEL_CATEGORY")
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.toMangas(), hasNextPage = document.selectFirst(".next.page-numbers") != null)
    }

    // Novels are text, and the site forgets a few of them in their category
    private fun Document.toMangas() = select(".listagem .item a").filterNot { "(Novel)" in it.text() }.map { element ->
        SManga(
            url = getUrlWithoutDomain(element.absUrl("href")),
            title = element.selectFirst("h2")!!.text(),
            thumbnailUrl = element.selectFirst("img")?.originalUrl(),
        )
    }

    // The site shows covers 178 px wide, the file without the suffix is the original
    private fun Element.originalUrl() = absUrl("src").replace("_178.", ".")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val seriesUrl = when (url.pathSegments.first()) {
            "yaoi" -> url.toString()
            "ler" -> client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst(".capa_video a")!!.absUrl("href")
            else -> return null
        }
        val manga = SManga(url = getUrlWithoutDomain(seriesUrl), title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().toMangas()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val paragraphs = document.select(".serie-texto p")
        val altName = paragraphs.flatMap { it.textNodes() }.find { ALT_NAME_LABEL in it.text() }?.also { it.remove() }
        val categories = document.select(".serie-infos a").map { it.text() }
        val updatedManga = SManga(
            url = getUrlWithoutDomain(document.location()),
            title = document.selectFirst("h1")!!.text()
                .substringAfter("Ler").substringBeforeLast("Online")
                .trim(),
            altTitles = listOfNotNull(altName?.text()?.substringAfter(ALT_NAME_LABEL)?.trim()),
            thumbnailUrl = document.selectFirst(".serie-capa img")?.originalUrl(),
            status = when {
                "Completo" in categories || "Concluído" in categories -> SManga.Status.COMPLETED
                "Hiatus" in categories -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = categories.firstNotNullOfOrNull(::comicTypeLanguage),
            contentRating = if ("Adulto" in categories) SManga.ContentRating.Adults else null,
            description = paragraphs.fold(MarkdownDescription.Builder()) { builder, paragraph -> builder.description(paragraph) }.build(),
            genres = categories,
        )
        val updatedChapters = document.select(".capitulos li:has(a)").map { element ->
            val link = element.selectFirst("a")!!
            SChapter(
                url = getUrlWithoutDomain(link.absUrl("href")),
                name = link.text(),
                number = element.attr("data-cap").toDoubleOrNull() ?: Double.NaN,
            )
        }.asReversed()

        return SMangaUpdate(updatedManga, updatedChapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().select("#images_all img").mapIndexed { index, element ->
        Page(index, imageUrl = element.absUrl("src"))
    }

    companion object {
        private const val NOVEL_CATEGORY = 15
        private const val ALT_NAME_LABEL = "Nome alternativo:"
    }
}
