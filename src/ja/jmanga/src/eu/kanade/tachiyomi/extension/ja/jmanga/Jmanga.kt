package eu.kanade.tachiyomi.extension.ja.jmanga

import eu.kanade.tachiyomi.multisrc.mangareader.MangaReader
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseCount
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class Jmanga : MangaReader() {

    override fun addPage(page: Int, builder: HttpUrl.Builder) {
        builder.addQueryParameter("p", page.toString())
    }

    // =============================== Search ===============================

    override val searchPathSegment = ""
    override val searchKeyword = "q"

    // Stored urls aren't percent-encoded; chapter pages are /read/<name>/ja/chapter-<number>-raw/
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (url.host != baseUrl.toHttpUrl().host || segments.size < 2 || segments[0] != "read") return null
        val slug = if (segments.size > 2) segments[1] + "-raw" else segments[1]
        val manga = SManga(url = "/read/$slug/", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga().takeIf { it.title.isNotEmpty() }
    }

    override fun parseMangaDetails(document: Document, manga: SManga) {
        super.parseMangaDetails(document, manga)
        manga.stats = SManga.Stats(views = document.selectFirst(".anisc-info .view")?.text()?.parseCount())
        val votes = document.selectFirst("[data-name=voted]")?.text()?.toIntOrNull()?.takeIf { it > 0 } ?: return
        manga.rating = SManga.Rating.of(document.selectFirst("[data-name=rating]")?.text()?.toDoubleOrNull(), 10, votes)
    }

    // ============================== Chapters ==============================

    override val chapterIdSelect = "ja-chaps"

    // =============================== Pages ================================

    override fun getAjaxUrl(id: String): String = "$baseUrl/json/chapter?mode=vertical&id=$id"

    // =============================== Filters ==============================

    override fun getFilterList(data: JsonElement?) = FilterList(
        Note,
        TypeFilter(),
        getSortFilter(),
    )

    override fun sortFilterValues(): Array<Pair<String, String>> = arrayOf(
        Pair("デフォルト", "default"),
        Pair("最新の更新", "latest-updated"),
        Pair("最も見られました", "most-viewed"),
        Pair("Title [A-Z]", "title-az"),
        Pair("Title [Z-A]", "title-za"),
    )
}
