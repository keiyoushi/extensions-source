package eu.kanade.tachiyomi.extension.th.haremmanga

import eu.kanade.tachiyomi.multisrc.zmanga.ZManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class HaremManga : ZManga() {

    override val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("th"))

    override val searchPath = "advance-search"

    override val typeFilterValues = arrayOf(
        "All" to "",
        "Manga" to "Manga",
        "Manhua" to "Manhua",
        "Manhwa" to "Manhwa",
        "One-shot" to "One-shot",
        "Doujinshi" to "Doujinshi",
    )

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val update = super.getMangaUpdate(manga, chapters, fetchDetails, fetchChapters)
        return SMangaUpdate(update.manga) { update.chapters().newestFirst() }
    }

    // The site sorts by date: a series uploaded at once comes oldest first.
    private fun List<SChapter>.newestFirst(): List<SChapter> {
        val first = firstOrNull()?.number ?: return this
        val last = last().number ?: return this
        return if (first < last) asReversed() else this
    }

    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        number = name.substringAfterLast(' ').toDoubleOrNull() ?: Double.NaN
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val page = client.get(url, Fetch.DOCUMENT).asJsoup()
        // A chapter's address doesn't always start with the slug of its series, so follow its link.
        val seriesLink = page.selectFirst("#chSidenav .coverz a")?.absUrl("href")
        val document = if (seriesLink == null) page else client.get(seriesLink, Fetch.DOCUMENT).asJsoup()

        val seriesTitle = document.selectFirst(".series-title h2")?.text() ?: return null
        return mangaDetailsParse(document).apply {
            this.url = document.location().toHttpUrl().encodedPath
            title = seriesTitle
            initialized = true
        }
    }
}
