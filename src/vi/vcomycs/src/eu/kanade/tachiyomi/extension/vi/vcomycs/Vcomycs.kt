package eu.kanade.tachiyomi.extension.vi.vcomycs

import eu.kanade.tachiyomi.multisrc.vivicomi.ViViComi
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.SManga
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

@Source
abstract class Vcomycs : ViViComi() {

    // The domain is numbered, this address redirects to the current one
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = listOf(
        client.get("https://vivicomi.top", Fetch.DOCUMENT).use { it.request.url.toString() },
    )

    // The address series had before the site was rebuilt, which saved ones still have
    override fun storedUrl(slug: String): String = "/truyen-tranh/$slug/"

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/" + manga.url.removeSurrounding("/truyen-tranh/", "/")

    // The site adds its own paragraph about the chapters after the summary, or instead of it
    override fun parseSummary(document: Document): String? = document.selectFirst(".vivi-copy")?.wholeText()
        ?.substringBefore("\n\n")
        ?.takeUnless { "chương trên ViViComi" in it }
        ?.removePrefix("Giới thiệu ")
        ?.removeSuffix(" Xem thêm")
}
