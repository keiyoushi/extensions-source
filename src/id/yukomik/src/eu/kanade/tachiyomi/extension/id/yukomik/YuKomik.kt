package eu.kanade.tachiyomi.extension.id.yukomik

import eu.kanade.tachiyomi.multisrc.qwikkomik.QwikKomik
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.utils.asJsoup
import okhttp3.OkHttpClient

@Source
abstract class YuKomik : QwikKomik() {

    override val listRoute = "comic-list"

    override val types = listOf("Manga", "Manhwa", "Manhua", "Doujinshi", "Eroge", "Webtoon", "Comic")

    override val statuses = listOf(
        "Ongoing" to "status/on-going",
        "Completed" to "status/end",
        "Hiatus" to "status/hiatus",
        "Upcoming" to "status/upcoming",
        "Cancelled" to "status/canceled",
    )

    override val imageProxy = "https://cdn.imgkomik.xyz"

    // The bare domain links to the site's current address
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = client.get("https://yukomik.com/", Fetch.DOCUMENT).asJsoup()
        .select("a.cta--website")
        .map { it.absUrl("href") }
}
