package eu.kanade.tachiyomi.extension.tr.lethescans

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class LetheScans : MangaThemesia() {

    // The site also has two novels, which are text only
    override fun searchMangaSelector() = ".listupd .bs .bsx:not(:has(.type.Novel))"

    // The reader wraps the address of its series in curly quotes
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.first() == "manga") return super.getMangaByUrl(url)
        val series = client.get(url, Fetch.DOCUMENT).asJsoup()
            .selectFirst(".ts-breadcrumb a[href*=/manga/]")
            ?: return null
        return super.getMangaByUrl(series.absUrl("href").toHttpUrl())
    }

    // LiteSpeed moves the reader's data to a script made for each page
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val scriptUrl = document.selectFirst("script[data-src*=/litespeed/js/]")!!.absUrl("data-src")
        val script = client.get(scriptUrl, Fetch.SCRIPT.from(document.location())).body.string()
        return JSON_IMAGE_LIST_REGEX.find(script)!!.groupValues[1]
            .parseAs<List<String>>()
            .mapIndexed { index, url -> Page(index, imageUrl = url) }
    }
}
