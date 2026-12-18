package eu.kanade.tachiyomi.extension.en.onepunchmanonline

import eu.kanade.tachiyomi.multisrc.solomanga.SoloManga
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import okhttp3.Request
import org.jsoup.nodes.Document

@Source
abstract class OnePunchManOnline : SoloManga() {

    override val mangaTitle = "One Punch Man"

    override val imageHosts = listOf("images.mangafreak.me")

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        author = "ONE"
        artist = "Murata Yusuke"
        status = SManga.Status.ONGOING
        genres = listOf("Action", "Comedy", "Superhero", "Seinen")
        description = "One-Punch Man is a superhero who has trained so hard that his hair has fallen out, and who can overcome any enemy with one punch."
    }

    // Image host (mangafreak) returns 403 when a Referer from this site is sent
    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .removeHeader("Referer")
        .build()
}
