package eu.kanade.tachiyomi.extension.en.readberserkmanga

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ReadBerserkManga : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Berserk", "berserk"),
        Pair("Guidebook", "berserk-official-guidebook"),
        Pair("Colored", "berserk-colored"),
        // Pair("Motion Comic", "berserk-the-motion-comic"), // Video
        Pair("Duranki", "duranki"),
        Pair("Gigantomakhia", "gigantomakhia"),
        Pair("Futatabi", "futatabi"),
        Pair("Berserk Spoilers & RAW", "berserk-spoilers-raw"),
    )

    override fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        description = document.select("div.card-body > p").text()
        title = document.select("h2 > span").text()
        thumbnailUrl = document.select(".card-img-right").attr("abs:src")
    }

    override fun chapterListSelector(): String = "tbody > tr"

    override fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        name = element.select("td:first-child").text()
        setUrlWithoutDomain(element.select("a.btn-primary").attr("abs:href"))
        dateUpload = dateFormat.tryParseDate(element.select("td:nth-child(2)").text())
    }

    override fun pageListParse(document: Document): List<Page> = document.select("div.pages img.pages__img").mapIndexed { index, element ->
        Page(index, imageUrl = element.attr("abs:src"))
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
