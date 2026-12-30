package eu.kanade.tachiyomi.extension.en.oots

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
import keiyoushi.utils.getPreferencesLazy
import kotlin.time.Clock

@Source
abstract class OOTS : KeiSource() {

    override val supportsLatest = false
    private val preferences by getPreferencesLazy()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val manga = SManga.create().apply {
            title = "The Order Of The Stick"
            artist = "Rich Burlew"
            author = "Rich Burlew"
            status = SManga.Status.ONGOING
            url = "/comics/oots.html"
            description = "Having fun with games."
            thumbnailUrl = "https://i.giantitp.com/redesign/Icon_Comics_OOTS.gif"
            initialized = true
        }

        return MangasPage(listOf(manga), false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(emptyList(), false)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchChapters) return SMangaUpdate(manga, chapters)

        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val elements = document.select("p.ComicList a")

        val currentTimeMillis = Clock.System.now().toEpochMilliseconds()
        val prefs = preferences
        val editor = prefs.edit()

        val chapterList = elements.map { element ->
            SChapter.create().apply {
                url = element.attr("href")
                name = element.text()

                val numberMatch = NUMBER_REGEX.find(url)
                val numberStr = numberMatch?.groupValues?.get(1) ?: ""
                chapterNumber = numberStr.toFloatOrNull() ?: -1f

                if (numberStr.isNotEmpty()) {
                    if (!prefs.contains(numberStr)) {
                        editor.putLong(numberStr, currentTimeMillis)
                    }
                    dateUpload = prefs.getLong(numberStr, currentTimeMillis)
                } else {
                    dateUpload = currentTimeMillis
                }
            }
        }.distinctBy { it.url }

        editor.apply()

        return SMangaUpdate(manga, chapterList.reversed())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val imageUrl = document.select("td[align='center'] > img").attr("abs:src")
        return listOf(Page(0, imageUrl = imageUrl))
    }

    companion object {
        private val NUMBER_REGEX = """oots(\d+)\.html""".toRegex()
    }
}
