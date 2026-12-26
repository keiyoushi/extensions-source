package eu.kanade.tachiyomi.extension.zh.mh160

import eu.kanade.tachiyomi.multisrc.qtcms.QTcms
import keiyoushi.annotation.Source
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.attrOrNull
import org.jsoup.nodes.Document

@Source
abstract class Mh160 : QTcms() {

    override val searchPath = "statics/searchelxt1e1.aspx"

    override val categoryUrl get() = mobileUrl

    override val categories = CATEGORIES

    override val chapterSelector = "ul[id^=mh-chapter-list-ol] li a, ul[id^=chapterList_ul] li a"

    override fun parseSearch(document: Document): MangasPage {
        val mangas = document.select("ul.mh-search-list > li").mapNotNull {
            val link = it.selectFirst(".mh-works-title h4 a") ?: return@mapNotNull null
            SManga(
                url = getUrlWithoutDomain(link.absUrl("href")),
                title = link.text(),
                thumbnailUrl = it.selectFirst(".mh-nlook-w img")?.coverUrl(),
            )
        }
        return MangasPage(mangas, hasNextPage = false)
    }

    override fun parseCategory(document: Document): MangasPage {
        val mangas = document.select("#listbody li").map {
            SManga(
                url = getUrlWithoutDomain(it.selectFirst("a.ImgA")!!.absUrl("href")),
                title = it.selectFirst("a.txtA")!!.text(),
                thumbnailUrl = it.selectFirst("img")?.coverUrl(),
            )
        }
        // The page has no link to the next one
        return MangasPage(mangas, hasNextPage = mangas.size == 12)
    }

    // The site answers with its desktop page or its mobile one, which has no status
    override fun parseDetails(document: Document, url: String): SManga {
        val author = document.property("og:novel:author")
        return SManga(
            url = url,
            title = document.selectFirst(".mh-date-info-name h4 a, .txtItme.h1")!!.text(),
            thumbnailUrl = document.selectFirst(".mh-date-bgpic img, #Cover img")?.coverUrl(),
            author = author,
            artist = author,
            status = parseStatus(document.selectFirst(".works-info-tc span:contains(状态) em")?.text()),
            description = MarkdownDescription.Builder().description(document.selectFirst("#workint, .detailContent p")).build(),
            genres = listOfNotNull(document.property("og:novel:category")),
        )
    }

    private fun Document.property(name: String) = selectFirst("meta[property=$name]")?.attrOrNull("content")
}
