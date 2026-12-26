package eu.kanade.tachiyomi.extension.zh.laimanhua

import eu.kanade.tachiyomi.multisrc.qtcms.QTcms
import keiyoushi.annotation.Source
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class Laimanhua : QTcms() {

    override val searchPath = "statics/search.aspx"

    override val categories = CATEGORIES

    override val chapterSelector = ".plist li a"

    override val supportsRelatedMangas = true

    override fun parseSearch(document: Document) = MangasPage(
        document.select("#dmList li").map { it.toSManga() },
        hasNextPage = document.selectFirst(".NewPages a:contains(下一页)") != null,
    )

    private fun Element.toSManga(): SManga {
        val link = selectFirst("a.pic")!!
        val cover = link.selectFirst("img")!!
        return SManga(
            url = getUrlWithoutDomain(link.absUrl("href")),
            title = cover.attr("alt"),
            thumbnailUrl = cover.coverUrl(),
        )
    }

    override fun parseDetails(document: Document, url: String) = SManga(
        url = url,
        title = document.selectFirst(".intro_l h1")!!.text(),
        thumbnailUrl = document.selectFirst(".info_cover img")?.coverUrl(),
        author = document.info("原著作者"),
        status = parseStatus(document.info("连载状态")),
        description = MarkdownDescription.Builder().description(document.selectFirst(".introduction")).build(),
        genres = listOfNotNull(document.info("剧情类别")),
    )

    private fun Document.info(label: String) = selectFirst(".info p:contains($label)")?.text()?.substringAfter('：')?.ifEmpty { null }

    override suspend fun getRelatedMangaList(manga: SManga) = getSeries(manga).select("#similarList li").map { it.toSManga() }
}
