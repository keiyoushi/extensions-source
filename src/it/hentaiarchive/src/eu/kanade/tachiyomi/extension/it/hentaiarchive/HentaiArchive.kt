package eu.kanade.tachiyomi.extension.it.hentaiarchive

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
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class HentaiArchive : KeiSource() {

    override val supportsLatest = false

    // ============================== Popular ===============================
    override suspend fun getPopularMangaList(page: Int): MangasPage = client.get("$baseUrl/category/hentai-recenti/page/$page/", Fetch.DOCUMENT).asJsoup().parseMangasPage()

    // =============================== Latest ===============================
    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // =============================== Search ===============================
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/page/$page/".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .build()

        return client.get(url, Fetch.DOCUMENT).asJsoup().parseMangasPage()
    }

    private fun Document.parseMangasPage(): MangasPage {
        val mangas = select("article.post-card").map { element ->
            val link = element.selectFirst(".post-card__tile-title a")!!
            SManga.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                title = link.text()
                thumbnailUrl = element.selectFirst("img.post-card__image")?.absUrl("src")
            }
        }

        val hasNextPage = selectFirst("nav[aria-label=Paginazione] a[rel=next]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull { it.isNotEmpty() } == null) return null
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // A category or listing page has no reader
        val firstPage = document.selectFirst("ol.comic__pages img") ?: return null

        return document.parseMangaDetails(url.encodedPath).apply {
            thumbnailUrl = firstPage.absUrl("src")
            initialized = true
        }
    }

    // =============================== Details ==============================
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = if (fetchDetails) {
            client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().parseMangaDetails(manga.url)
        } else {
            manga
        }

        val chapter = SChapter.create().apply {
            url = manga.url
            chapterNumber = 1F
            name = "Chapter"
        }

        return SMangaUpdate(details, listOf(chapter))
    }

    private fun Document.parseMangaDetails(mangaUrl: String) = SManga.create().apply {
        url = mangaUrl
        title = selectFirst("h1.title-post")!!.text()
        genre = select("p.single-post__cats a").joinToString { it.text() }.ifEmpty { null }
        description = selectFirst(".synopsis__text")?.text()
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
    }

    // =============================== Pages ================================
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        return document.select("ol.comic__pages a[data-comic-page]").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("href"))
        }
    }
}
