package eu.kanade.tachiyomi.extension.en.readonepunchmanmangaonlinetwo

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ReadOnePunchManMangaOnlineTwo : MangaCatalog() {
    override val sourceList = listOf(
        Pair("One Punch Man", "one-punch-man"),
        Pair("Official", "one-punch-man-official"),
        Pair("Onepunch-Man (ONE)", "onepunch-man-one"),
        Pair("Colored", "one-punch-man-colored"),
        Pair("Mob Psycho 100", "mob-psycho-100"),
        Pair("Reigen", "reigen"),
        Pair("Versus (ONE)", "versus"),
        Pair("Bug Ego", "bug-ego"),
        Pair("Eyeshield 21", "eyeshield-21"),
    ).sortedBy { it.first }.distinctBy { it.second }

    override fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        description = document.select("div.card-body > p").text()
        title = document.select("h2 > span").text().substringAfter("Manga: ").trim()
        thumbnailUrl = document.select(".card-img-right").attr("abs:src")
    }

    override fun chapterListSelector(): String = "tbody > tr"

    override fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        name = element.select("td:first-child").text()
        setUrlWithoutDomain(element.select("a").attr("abs:href"))
        dateUpload = dateFormat.tryParseDate(element.select("td:nth-child(2)").text())
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
