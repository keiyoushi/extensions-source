package eu.kanade.tachiyomi.extension.hi.indimanga

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

@Source
abstract class IndiManga : Madara() {
    override val chapterMode = ChapterMode.MangaAjax

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val first = fetchChapterDocument(chapterUrl)
        if (first.selectFirst(".reading-content")?.text()?.contains("Chapter Locked") == true) {
            throw IOException("Chapter locked — log in and unlock it with coins in WebView")
        }
        val document = if (first.selectFirst("#single-pager") != null) {
            client.get(chapterUrl.toHttpUrl().newBuilder().addQueryParameter("style", "list").build(), Fetch.DOCUMENT).asJsoup()
        } else {
            first
        }
        return parsePages(document)
    }
}
