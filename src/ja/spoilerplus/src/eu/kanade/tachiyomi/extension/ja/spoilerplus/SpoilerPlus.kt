package eu.kanade.tachiyomi.extension.ja.spoilerplus

import eu.kanade.tachiyomi.multisrc.spoilerplus.SpoilerPlus
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.attrOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class SpoilerPlus : SpoilerPlus() {

    override val mangaListSelector = "div.items article.item"

    override fun Element.toSManga(): SManga {
        val link = selectFirst("h3 a")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().pathSegments.first(),
            title = link.text().removeSuffix(titleSuffix),
            thumbnailUrl = selectFirst("div.image img")?.attrOrNull("abs:data-src"),
        )
    }

    override fun slugFromUrl(url: HttpUrl): String? = url.pathSegments.first().takeIf { it.endsWith("-raw-free") }

    // Series pages decode their path twice, so a literal % or + needs one more round of escaping
    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(manga.url.replace("%", "%25").replace("+", "%2B"))
        .addPathSegment("")
        .build()
        .toString()

    override suspend fun getLatestMangaList(page: Int) = getMangaList(listUrl(page, null))

    // Encoded once more, as listing paths are decoded twice too
    override fun listUrl(page: Int, term: Pair<String, String>?): HttpUrl = baseUrl.toHttpUrl().newBuilder().apply {
        term?.let { (path, segment) -> addPathSegment(path).addPathSegment(segment) }
        if (page > 1) addPathSegment("page").addPathSegment(page.toString())
        addPathSegment("")
    }.build()

    override fun parseDetails(document: Document, slug: String): SManga {
        val info = document.selectFirst("article#item-detail")!!
        val mangaTitle = info.selectFirst("h1.title-detail")!!.text().removeSuffix(titleSuffix)

        // The synopsis opens with a bold "<romanized title> Raw free" line
        val paragraphs = info.select("div.detail-content > p:not(.shortened)")
        val romanized = paragraphs.firstOrNull()?.takeIf { it.text() == it.selectFirst("strong")?.text() }
        return SManga(
            url = slug,
            title = mangaTitle,
            thumbnailUrl = info.selectFirst("div.col-image img")?.attrOrNull("abs:src"),
            author = info.selectFirst("li.author p.col-xs-8")?.text()?.takeIf { it != "更新中" },
            status = when (info.selectFirst("li:has(i.fa-rss) p.col-xs-8")?.text()) {
                "連載中" -> SManga.Status.ONGOING
                "完結" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            genres = info.select("li.kind p.col-xs-8 a").map { it.text() }.distinct(),
            altTitles = listOfNotNull(
                romanized?.text()?.let { ROMANIZED_SUFFIX.replace(it, "") },
                info.selectFirst("li:has(i.fa-link) p.col-xs-8")?.text(),
            ).filter { it != mangaTitle },
            description = MarkdownDescription.Builder().apply {
                paragraphs.filter { it !== romanized }.forEach { description(it) }
            }.build(),
        )
    }

    override fun parseChapters(document: Document): List<SChapter> = document.select("div.list-chapter li.row:not(.heading)").map { element ->
        val link = element.selectFirst("a")!!
        SChapter(
            url = link.absUrl("href").toHttpUrl().pathSegments.filter { it.isNotEmpty() }.joinToString("/"),
            name = link.text(),
            dateUpload = parseDate(element.selectFirst("div.col-xs-4")?.text()),
        )
    }

    companion object {
        private val ROMANIZED_SUFFIX = Regex("""\s+Raw(\s+free)?$""", RegexOption.IGNORE_CASE)
    }
}
