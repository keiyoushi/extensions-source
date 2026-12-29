package eu.kanade.tachiyomi.extension.all.coda

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class CODA : KeiSource() {

    override val supportsLatest = false

    private val siteLang get() = if (lang == "zh") "cn" else lang

    override fun getHomeUrl() = "$baseUrl/closed.html"

    override suspend fun getPopularMangaList(page: Int) = MangasPage(works.map { it.toSManga(baseUrl, lang) }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val mangas = works.filter { it.matches(query) }.map { it.toSManga(baseUrl, lang) }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || (url.queryParameter("lang") ?: "ja") != siteLang) return null
        val id = VIEWER_PATH.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return null
        return works.find { it.id == id }?.toSManga(baseUrl, lang)
    }

    override fun getMangaUrl(manga: SManga) = viewerUrl(manga.url)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        works.first { it.id == manga.url }.toSManga(baseUrl, lang),
        listOf(SChapter(url = manga.url, name = "Chapter")),
    )

    override fun getChapterUrl(chapter: SChapter) = viewerUrl(chapter.url)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val suffix = if (lang == "ja") "" else "_$siteLang"
        return List(works.first { it.id == chapter.url }.pageCount) {
            Page(it, imageUrl = "$baseUrl/closed-assets/img/manga${chapter.url}_${it + 1}$suffix.jpg")
        }
    }

    private fun viewerUrl(id: String) = "$baseUrl/closed-sp/manga-sp-viewer-$id.html?lang=$siteLang"

    companion object {
        private val VIEWER_PATH = Regex("""/closed-sp/manga-sp-viewer-(\d+)\.html""")
    }
}
