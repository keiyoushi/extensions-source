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
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class BRYaoi : KeiSource() {

    override val supportsLatest = false
    // ====================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    // ====================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // ====================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/yaoi/page/$page".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("cat", "-$NOVEL_CATEGORY")
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // Novels are text, and the site forgets a few of them in their category
        val mangas = document.select(".listagem .item a").filterNot { "(Novel)" in it.text() }.map { element ->
            SManga.create().apply {
                title = element.selectFirst("h2")!!.text()
                thumbnailUrl = element.selectFirst("img")?.absUrl("src")
                setUrlWithoutDomain(element.absUrl("href"))
            }
        }
        return MangasPage(mangas, hasNextPage = document.selectFirst(".next.page-numbers") != null)
    }

    // ====================== Details ================================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val updatedManga = SManga.create().apply {
            title = document.selectFirst("h1")!!.text()
                .substringAfter("Ler").substringBeforeLast("Online")
                .trim()
            thumbnailUrl = document.selectFirst(".serie-capa img")?.absUrl("src")
            description = document.select(".serie-texto p").joinToString("\n") { it.text() }
            genres = document.select(".serie-infos a").map { it.text() }

            setUrlWithoutDomain(document.location())
        }

        // ====================== Chapters ================================

        val updatedChapters = document.select(".capitulos a").map { element ->
            SChapter.create().apply {
                name = element.text()
                setUrlWithoutDomain(element.absUrl("href"))
            }
        }.reversed()

        return SMangaUpdate(updatedManga, updatedChapters)
    }

    // ====================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().select("#images_all img").mapIndexed { index, element ->
        Page(index, imageUrl = element.absUrl("src"))
    }

    companion object {
        private const val NOVEL_CATEGORY = 15
    }
}
