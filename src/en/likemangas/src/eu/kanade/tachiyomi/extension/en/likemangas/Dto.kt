package eu.kanade.tachiyomi.extension.en.likemangas

import eu.kanade.tachiyomi.source.model.SChapter
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

@Serializable
class NextImageTokenDto(
    private val data: String,
) {
    fun imageNames(): List<String> = String(decodeBase64(data), Charsets.UTF_8).parseAs<List<String>>()
}

@Serializable
class ChapterListDto(
    @SerialName("list_chap") private val listChap: String,
    private val nav: String,
) {
    fun toChapters(baseUrl: String): List<SChapter> {
        val document = Jsoup.parseBodyFragment(listChap, baseUrl)

        return document.select(".wp-manga-chapter").mapNotNull { it.toChapter(baseUrl) }
    }

    fun lastPage(): Int = loadListChapterRegex.findAll(nav)
        .mapNotNull { it.groupValues[1].toIntOrNull() }
        .maxOrNull()
        ?: 1
}

internal fun Element.toChapter(baseUrl: String): SChapter? {
    val link = selectFirst("a") ?: return null
    val name = link.text()
    val url = link.absUrl("href")

    if (name.isBlank() || url.isBlank()) return null

    return SChapter.create().apply {
        this.url = urlWithoutDomain(url, baseUrl)
        this.name = name
        date_upload = chapterDateFormat.tryParseDate(
            selectFirst(".chapter-release-date")?.text(),
            ZoneOffset.UTC,
        )
    }
}

internal fun decodeBase64(value: String): ByteArray {
    val normalized = value.replace('-', '+').replace('_', '/')
    val padded = normalized.padEnd((normalized.length + 3) / 4 * 4, '=')
    return Base64.getMimeDecoder().decode(padded)
}

private val chapterDateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
private val loadListChapterRegex = Regex("""load_list_chapter\((\d+),""")
