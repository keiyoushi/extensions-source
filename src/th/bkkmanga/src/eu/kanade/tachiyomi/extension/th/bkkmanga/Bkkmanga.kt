package eu.kanade.tachiyomi.extension.th.bkkmanga

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Bkkmanga : MadaraNoAjax() {

    override val supportsPostId = false

    override val chapterMode = ChapterMode.MangaAjax

    override val chapterDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    override val filterGenresSelector = "div.genres li:not(:has(a[href$=/$LEFT_OUT_GENRE/]))"

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()

    @Volatile
    private var leftOutPaths: Set<String>? = null

    // The cards of the lists don't show genres
    private suspend fun getLeftOutPaths(): Set<String> {
        leftOutPaths?.let { return it }
        val paths = mutableSetOf<String>()
        var page = 1
        do {
            val list = super.archivePage(page++, "", "/$genreDirectory/$LEFT_OUT_GENRE/", "")
            list.mangas.mapTo(paths) { it.url }
        } while (list.hasNextPage)
        return paths.also { leftOutPaths = it }
    }

    private suspend fun MangasPage.withoutLeftOut(): MangasPage {
        val paths = getLeftOutPaths()
        return MangasPage(mangas.filterNot { it.url in paths }, hasNextPage)
    }

    override suspend fun archivePage(page: Int, order: String, path: String, query: String) = super.archivePage(page, order, path, query).withoutLeftOut()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = super.getSearchMangaList(page, query, filters).withoutLeftOut()

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga {
        if (document.selectFirst("div.genres-content a[href$=/$LEFT_OUT_GENRE/]") != null) throw Exception("This series is not available")
        return super.parseDetails(document, id, preserveUrl)
    }

    override fun chapterFromElement(element: Element, mangaPath: String): SChapter? = super.chapterFromElement(element, mangaPath)?.apply {
        volume = element.selectFirst("a")!!.absUrl("href").toHttpUrl().pathSegments
            .firstNotNullOfOrNull { VOLUME_REGEX.matchEntire(it)?.groupValues?.get(1)?.toInt() }
    }

    companion object {
        private const val LEFT_OUT_GENRE = "shotacon"
        private val VOLUME_REGEX = Regex("""เล่ม(\d+)""")
    }
}
