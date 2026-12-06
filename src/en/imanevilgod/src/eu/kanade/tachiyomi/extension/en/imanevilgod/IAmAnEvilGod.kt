package eu.kanade.tachiyomi.extension.en.imanevilgod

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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class IAmAnEvilGod : KeiSource() {

    override val supportsLatest = false
    // --- Catalogue (single entry) ---

    private fun createManga() = SManga.create().apply {
        title = "I'm An Evil God"
        url = "/"
        status = SManga.Status.UNKNOWN
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(createManga()), false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(listOf(createManga()), false)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = createManga().takeIf { url.host == baseUrl.toHttpUrl().host }

    // --- Manga details & chapter list ---

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val doc = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()

        val details = SManga.create().apply {
            title = "I'm An Evil God"
            url = "/"
            status = SManga.Status.UNKNOWN
            description = "Across the realms, the manliest and most handsome evil god in history! " +
                "Xie Yan crosses over and falls into the vixen's lair..."
            thumbnailUrl = doc.selectFirst("meta[property=og:image]")?.attr("content")
        }

        // Chapters are <a> tags inside the paragraph with class "has-medium-font-size"
        val chapterList = doc.select("p.has-medium-font-size a[href*=imanevilgod.com]")
            .mapIndexed { index, el ->
                SChapter.create().apply {
                    name = el.text()
                    setUrlWithoutDomain(el.absUrl("href"))
                    chapterNumber = index.toFloat()
                }
            }

        return SMangaUpdate(details, chapterList)
    }

    // --- Page list ---

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val doc = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        // Chapter pages are <img> tags inside the post content
        return doc.select("div.entry-content img")
            .mapIndexed { index, el ->
                Page(index, "", el.absUrl("src").ifEmpty { el.absUrl("data-src") })
            }
    }
}
