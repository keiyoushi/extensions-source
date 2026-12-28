package eu.kanade.tachiyomi.extension.en.culturecomics

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import okhttp3.HttpUrl

@Source
abstract class CultureComics : KeiSource() {

    val parser = CultureComicsParser(client, baseUrl)

    override suspend fun getPopularMangaList(page: Int): MangasPage = parser.getPopularMangaList(page)

    override suspend fun getLatestMangaList(page: Int) = parser.getLatestMangaList(page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = parser.getSearchMangaList(query)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = parser.getMangaByUrl(url)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = parser.getMangaUpdate(manga)

    override fun getMangaUrl(manga: SManga): String = parser.getMangaUrl(manga.url)

    override fun getChapterUrl(chapter: SChapter): String = parser.getChapterUrl(chapter.url)

    override suspend fun getPageList(chapter: SChapter): List<Page> = parser.getPageList(chapter)
}
