package eu.kanade.tachiyomi.extension.th.hentaithainet

import eu.kanade.tachiyomi.multisrc.hentaithai.HentaiThai
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class HentaiThaiNet : HentaiThai() {

    override fun latestUrl(page: Int): HttpUrl = forumUrl()
        .addQueryParameter("board", "1.${(page - 1) * PAGE_SIZE}")
        .build()

    private fun forumUrl(): HttpUrl.Builder = baseUrl.toHttpUrl().newBuilder().addPathSegments("forum/index.php")

    override fun mangaListParse(document: Document): List<SManga> = cssCardListParse(document)

    override val nextPageSelector = "button[onclick]:contains(เก่ากว่า), a[href]:contains(ถัดไป)"

    override fun tagUrl(tagId: String, page: Int): HttpUrl = forumUrl()
        .addQueryParameter("action", "tags")
        .addQueryParameter("tagid", tagId)
        .addQueryParameter("start", ((page - 1) * PAGE_SIZE).toString())
        .build()

    override val detailsSelector = ".card:has(h1)"

    override fun detailsTitle(document: Document): String = document.selectFirst("li.breadcrumb-item.active")!!.text().removePrefix("อ่าน: ")

    override fun detailsAltTitle(document: Document, title: String): String? = document.selectFirst(".card h1")?.text()?.removePrefix("$title | ")?.takeIf { it != title }

    override fun relatedMangaParse(document: Document): List<SManga> = cssCardListParse(document)

    override val pageSelector = "div.col-12 > p img.img-fluid:not([src*=change-to-bw])"

    companion object {
        private const val PAGE_SIZE = 24
    }
}
