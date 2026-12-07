package eu.kanade.tachiyomi.extension.ru.rutoki

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object RutokiParsers {

    fun parsePopular(document: Document): List<SManga> = document.select("#c-c-m-last-popular > a.c-c-m-lp-manga").mapNotNull { element ->
        element.toSManga(
            title = element.selectFirst(".c-c-m-lp-m-title")?.text(),
            image = element.selectFirst(".c-c-m-lp-m-image img"),
        )
    }

    fun parseLatest(document: Document): List<SManga> = document.select("#c-c-m-last-updates > .c-c-m-lu-manga").mapNotNull { element ->
        val link = element.selectFirst(".c-c-m-lu-m-i-name a") ?: return@mapNotNull null
        element.toSManga(
            title = link.text(),
            image = element.selectFirst(".c-c-m-lu-m-image img"),
            link = link,
        )
    }

    fun parseMangaDetails(document: Document, mangaUrl: String): SManga = SManga.create().apply {
        val titleElement = document.selectFirst("#c-c-mm-i-r-name") ?: document.selectFirst("h1")!!
        title = titleElement.text()
        url = mangaUrl
        description = document.selectFirst("#c-c-mm-d-desc")?.text()
        genre = document.select("#c-c-mm-i-right .c-c-m-lu-m-i-genres > div")
            .eachText()
            .filter { it.isNotBlank() }
            .takeIf { it.isNotEmpty() }
            ?.joinToString()
        thumbnailUrl = document.selectFirst("#c-c-mm-i-l-image img")?.absUrl("src")
        status = SManga.Status.UNKNOWN
    }

    fun parseChapterList(document: Document): List<SChapter> = document.select("#c-c-mm-c-panel-official .c-c-mm-c-l-l-line:not(.c-c-mm-c-l-l-header) a")
        .mapNotNull { element -> element.toSChapter(scanlator = "Основной") } +
        document.select("#c-c-mm-c-panel-our .c-c-mm-c-l-l-line:not(.c-c-mm-c-l-l-header) a")
            .mapNotNull { element -> element.toSChapter(scanlator = "Альтернативный") }

    private fun Element.toSManga(title: String?, image: Element?, link: Element = this): SManga? {
        val mangaUrl = link.absUrl("href")
        val mangaTitle = title?.takeIf { it.isNotBlank() } ?: link.attr("title").takeIf { it.isNotBlank() }
        if (mangaUrl.isBlank() || mangaTitle.isNullOrBlank()) return null

        return SManga.create().apply {
            url = mangaUrl.toHttpUrl().encodedPath
            this.title = mangaTitle
            thumbnailUrl = image?.absUrl("src")?.takeIf { it.isNotBlank() }
        }
    }

    private fun Element.toSChapter(scanlator: String?): SChapter? {
        val href = absUrl("href")
        if (href.isBlank()) return null

        val nameText = selectFirst("span[title=Глава]")?.text() ?: text()
        val dateText = selectFirst("span[title=Загружена]")?.text()

        return SChapter.create().apply {
            url = href.toHttpUrl().encodedPath
            name = nameText
            chapterNumber = nameText.toFloatOrNull() ?: -1f
            dateUpload = CHAPTER_DATE_FORMAT.tryParseDate(dateText, ZoneId.systemDefault())
            this.scanlator = scanlator
        }
    }

    private val CHAPTER_DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.forLanguageTag("ru"))
}

internal val CHAPTER_SUFFIX_REGEX = Regex("(?:[cn]\\d+(?:[.-]\\d+)?)$", RegexOption.IGNORE_CASE)

internal fun String.removeChapterSuffix(): String = replace(CHAPTER_SUFFIX_REGEX, "")
