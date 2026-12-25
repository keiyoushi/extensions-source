package eu.kanade.tachiyomi.extension.ja.spoilerplusac

import eu.kanade.tachiyomi.multisrc.spoilerplus.SpoilerPlus
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Locale

@Source
abstract class SpoilerPlusAc : SpoilerPlus() {

    override val mangaListSelector = "div.story_item"

    override fun Element.toSManga(): SManga {
        val link = selectFirst("div.mg_name a") ?: selectFirst("div.story_name a") ?: selectFirst("a")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().pathSegments.first { it.isNotEmpty() && it != "manga" },
            title = link.text().removeSuffix(titleSuffix),
            thumbnailUrl = selectFirst("div.story_images img")?.attrOrNull("abs:src"),
        )
    }

    override fun slugFromUrl(url: HttpUrl): String? {
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        return segments.getOrNull(1)?.takeIf { segments.firstOrNull() == "manga" && it.endsWith("-raw-free") }
    }

    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("manga")
        .addPathSegment(manga.url)
        .addPathSegment("")
        .build()
        .toString()

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("div.section_title:contains(毎日の更新) + div.recoment_box div.story_item")
            .map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override fun listUrl(page: Int, term: Pair<String, String>?): HttpUrl {
        term ?: return rankingUrl(page)
        return baseUrl.toHttpUrl().newBuilder()
            .addPathSegment(term.first)
            .addEncodedPathSegment(term.second)
            .apply {
                if (page > 1) {
                    addPathSegment("page")
                    addPathSegment(page.toString())
                } else {
                    addPathSegment("")
                }
            }
            .build()
    }

    override fun parseDetails(document: Document, slug: String): SManga {
        val info = document.selectFirst("div.detail_story")!!
        val rows = info.select("div.detail_listInfo div.item").associate { row ->
            row.selectFirst("div.info_label")!!.text() to row.selectFirst("div.info_value")!!
        }
        val mangaTitle = info.selectFirst("div.detail_name h1")!!.text().removeSuffix(titleSuffix)
        return SManga(
            url = slug,
            title = mangaTitle,
            thumbnailUrl = info.selectFirst("div.detail_avatar img")?.attrOrNull("abs:src"),
            author = rows["Author"]?.text()?.takeIf { it != UPDATING },
            artist = rows["Artist"]?.text()?.takeIf { it != UPDATING },
            status = when (rows["Status"]?.text()?.lowercase(Locale.ROOT)) {
                "on going", "ongoing" -> SManga.Status.ONGOING
                "completed", "complete" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            genres = rows["Categories"]?.select("a")?.map { it.text() }?.distinct().orEmpty(),
            altTitles = listOfNotNull(rows["Other name"]?.text()).filter { it.isNotBlank() && it != mangaTitle },
            description = document.selectFirst("div.detail_reviewContent")?.let { content ->
                content.select("div").remove()
                MarkdownDescription.Builder().apply { description(content) }.build()
            },
        )
    }

    override fun parseChapters(document: Document): List<SChapter> = document.select("div.chapter_box li div.item > a[href]").map { link ->
        SChapter(
            url = link.absUrl("href").toHttpUrl().pathSegments.filter { it.isNotEmpty() }.joinToString("/"),
            name = link.text(),
            dateUpload = parseDate(link.parent()?.selectFirst("p")?.text()),
        )
    }

    companion object {
        private const val UPDATING = "Updating"
    }
}
