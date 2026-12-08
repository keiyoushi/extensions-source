package eu.kanade.tachiyomi.extension.th.hentaithaicom

import eu.kanade.tachiyomi.multisrc.hentaithai.HentaiThai
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.textOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class HentaiThaiCom : HentaiThai() {

    override fun latestUrl(page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder().addPathSegment("page-$page").build()

    override fun mangaListParse(document: Document): List<SManga> = cardListParse(document, "a.doujin-item")

    private fun cardListParse(document: Document, cardSelector: String): List<SManga> = document.select(cardSelector).map { card ->
        SManga(
            url = mangaUrl(card.attr("abs:href")),
            title = card.selectFirst("h3")!!.text(),
            thumbnailUrl = card.selectFirst(".doujin-cover img.img-fluid")?.attrOrNull("abs:src")?.let { cover ->
                layeredImageUrl(cover, card.selectFirst("img.hc-card-layer")?.attrOrNull("abs:src"))
            },
        )
    }

    override val nextPageSelector = "a[href]:not(.disabled):contains(เก่ากว่า), a[href]:contains(ถัดไป)"

    override fun tagUrl(tagId: String, page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(if (page == 1) "tag-$tagId" else "tag-$tagId-page-$page")
        .build()

    override val detailsSelector = "#doujin-details"

    override fun detailsTitle(document: Document): String = document.selectFirst("#doujin-details h1")!!.text()

    override fun detailsAltTitle(document: Document, title: String): String? = document.selectFirst("#doujin-details h1 + p")?.textOrNull()

    override fun tagLabel(tag: Element): Pair<String?, String> {
        val tooltip = Jsoup.parseBodyFragment(tag.attr("title")).wholeText().trim()
        val (category, name) = TAG_TITLE_REGEX.matchEntire(tooltip)!!.destructured
        return category to name
    }

    override fun relatedMangaParse(document: Document): List<SManga> = cardListParse(document, ".recommended-desktop a.doujin-item")

    override val pageSelector = "section#image-container figure.manga-page:not(#image-bw) img.img-fluid"

    companion object {
        // Tag link tooltip, as text: `Artist: Son Yohsyu`
        private val TAG_TITLE_REGEX = Regex("""(\w+):\s*(.+)""")
    }
}
