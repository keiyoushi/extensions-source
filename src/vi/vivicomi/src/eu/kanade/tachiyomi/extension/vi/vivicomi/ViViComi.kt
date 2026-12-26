package eu.kanade.tachiyomi.extension.vi.vivicomi

import eu.kanade.tachiyomi.multisrc.vivicomi.ViViComi
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

@Source
abstract class ViViComi : ViViComi() {

    // The domain is numbered, this address redirects to the current one
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = listOf(
        client.get("https://vivicomi.top", Fetch.DOCUMENT).use { it.request.url.toString() },
    )

    // The site adds its own paragraph about the chapters after the summary, or instead of it
    override fun parseSummary(document: Document): String? = document.selectFirst(".vivi-copy")?.wholeText()
        ?.substringBefore("\n\n")
        ?.takeUnless { "chương trên ViViComi" in it }
        ?.removePrefix("Giới thiệu ")
        ?.removeSuffix(" Xem thêm")
}
