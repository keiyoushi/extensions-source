package eu.kanade.tachiyomi.extension.zh.manhuawu

import eu.kanade.tachiyomi.multisrc.mccms.MCCMSWeb
import eu.kanade.tachiyomi.multisrc.mccms.pcHeaders
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Manhuawu : MCCMSWeb() {

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val document = client.get(url, pcHeaders, Fetch.DOCUMENT).asJsoup()
        // A chapter page links back to its series
        val series = document.selectFirst(".read__crumb a[href*=/comic/]")?.absUrl("href")
            ?.let { client.get(it, pcHeaders, Fetch.DOCUMENT).asJsoup() }
            ?: document
        if (series.selectFirst(".de-info__box") == null) return null
        return mangaDetailsParse(series).apply { initialized = true }
    }

    // The site has no mobile domain
    override fun getMangaUrl(manga: SManga) = baseUrl.toHttpUrl().resolve(manga.url)!!.toString()

    override fun getChapterUrl(chapter: SChapter) = baseUrl.toHttpUrl().resolve(chapter.url)!!.toString()
}
