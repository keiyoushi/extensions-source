package eu.kanade.tachiyomi.extension.ro.romanga

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class RoManga : MadaraNoAjax() {

    override val chapterMode = ChapterMode.MangaAjax
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ro"))

    // The genre labels end with their number of series, like "Action (13)"
    override suspend fun fetchFilterData(): JsonElement = super.fetchFilterData().parseAs<List<GenreRoute>>()
        .map { GenreRoute(it.name.replace(SERIES_COUNT, ""), it.slug, it.path) }
        .toJsonElement()

    override fun processThumbnail(url: String?, fromSearch: Boolean): String? = url?.withoutWordPressSize()

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga = super.parseDetails(document, id, preserveUrl).apply {
        val votes = document.selectFirst("#countrate")?.text()?.toIntOrNull()
        rating = SManga.Rating.of(document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(), max = 5, votes = votes)
            .takeIf { votes != 0 }
        extraInfo = listOf(SManga.ExtraInfo("Anul apariției", document.selectFirst(".post-content_item:has(h5:contains(Release)) .summary-content")?.textOrNull()))
    }

    // The site lists the first chapter at the top
    override fun parseChapterList(document: Document, mangaPath: String): List<SChapter> = super.parseChapterList(document, mangaPath).asReversed()

    // Most chapters only have a title, where a number is part of the text: "Brau-1589", "Prima intalnire - Nr. 3987"
    override fun chapterFromElement(element: Element, mangaPath: String): SChapter? = super.chapterFromElement(element, mangaPath)?.apply {
        number = CHAPTER_NUMBER.find(name)?.groupValues?.get(1)?.toDouble()
    }

    companion object {
        private val SERIES_COUNT = Regex("""\s*\(\d+\)$""")
        private val CHAPTER_NUMBER = Regex("""^(?:(?:Capitolul|Cap|Episodul|Act|Partea|Cursa) )?(\d+(?:\.\d+)?)\b""")
    }
}
