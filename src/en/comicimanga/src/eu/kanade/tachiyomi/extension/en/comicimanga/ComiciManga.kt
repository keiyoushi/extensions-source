package eu.kanade.tachiyomi.extension.en.comicimanga

import eu.kanade.tachiyomi.multisrc.comiciviewer.ComiciViewer
import keiyoushi.annotation.Source
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response

@Source
abstract class ComiciManga : ComiciViewer() {

    override fun Response.toMangasPage(): MangasPage {
        val document = asJsoup()
        val mangas = document.select("div.series-list-item").map {
            SManga(
                url = it.selectFirst("a.series-list-item-link")!!.absUrl("href").toHttpUrl().seriesHash(),
                title = it.selectFirst("div.series-list-item-h")!!.text(),
                thumbnailUrl = it.selectFirst("img.series-list-item-img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("a.g-pager-link.mode-active + a.g-pager-link") != null
        return MangasPage(mangas, hasNextPage)
    }

    override fun getFilterOptions() = listOf(
        "Ranking" to "/ranking/manga",
        "Latest updates" to "/series/list/up",
        "New" to "/series/list/new",
        "Ongoing" to "/category/manga",
        "One shot" to "/category/manga/oneShot",
        "Completed" to "/category/manga/complete",
    )
}
