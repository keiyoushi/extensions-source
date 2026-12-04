package eu.kanade.tachiyomi.extension.en.gwtb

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

@Source
abstract class GWTB : KeiSource() {

    override val supportsLatest = false
    override suspend fun getPopularMangaList(page: Int) = SManga.create().apply {
        title = name
        url = "/index.php"
        author = "Kimmo Lemetti"
        artist = "Kimmo Lemetti"
        thumbnailUrl = "$baseUrl/images/yarr.jpg"
        description = "Because war can be boring too."
    }.let { MangasPage(listOf(it), false) }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val updatedChapters = if (fetchChapters) {
            client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().select(".fall > option:not(:first-child)").map {
                SChapter.create().apply {
                    name = it.ownText()
                    url = "/index.php?nro=${it.`val`()}"
                    chapterNumber = it.`val`().toFloat()
                }
            }
        } else {
            chapters
        }
        return SMangaUpdate(manga, updatedChapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val doc = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return listOf(Page(0, imageUrl = doc.selectFirst(".comic_title + img")!!.absUrl("src")))
    }

    override suspend fun getLatestMangaList(page: Int) = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = throw UnsupportedOperationException()
}
