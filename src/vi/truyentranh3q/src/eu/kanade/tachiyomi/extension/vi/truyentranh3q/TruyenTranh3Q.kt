package eu.kanade.tachiyomi.extension.vi.truyentranh3q

import eu.kanade.tachiyomi.multisrc.fastscan.FastScan
import eu.kanade.tachiyomi.multisrc.fastscan.MinChapterFilter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody

@Source
abstract class TruyenTranh3Q : FastScan() {

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        val body = FormBody.Builder()
            .add("_token", document.selectFirst("meta[name=csrf-token]")!!.attr("content"))
            .add("id", document.selectFirst(".loadchapter.btn-success")!!.attr("data-id"))
            .build()
        return client.post("$baseUrl/changeServer", Fetch.XHR.from(chapterUrl), body).parseAs<PagesDto>().toPageList()
    }

    // The site fails on every minimum number of chapters
    override fun getFilterList(data: JsonElement?) = FilterList(super.getFilterList(data).filterNot { it is MinChapterFilter })
}
