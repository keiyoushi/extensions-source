package eu.kanade.tachiyomi.extension.zh.yemancomic

import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.textOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** `/book/{id}` or `/books/{id}` or `/chapter/{id}/{chapter}.html` -> book id. */
fun HttpUrl.bookId(): String? {
    val segments = pathSegments
    for (i in segments.indices) {
        if (segments[i] == "book" || segments[i] == "books") {
            return segments.getOrNull(i + 1)?.takeIf { it.isNotBlank() }
        }
    }
    val chapterIndex = segments.indexOf("chapter")
    return if (chapterIndex >= 0) segments.getOrNull(chapterIndex + 1)?.takeIf { it.isNotBlank() } else null
}

fun mangaIdFromUrl(url: String): String? = url.toHttpUrlOrNull()?.bookId()
    ?: BOOK_ID_REGEX.find(url)?.groupValues?.getOrNull(1)

class MangaCard(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
)

class MangaDetails(
    val id: String,
    val title: String,
    val status: SManga.Status,
    val genre: String?,
    val description: String?,
    val thumbnailUrl: String?,
)

class ChapterData(
    val id: String,
    val name: String,
)

/** Mobile comic listing cards (`li.acgn-item`) shared by `/comiclists` and `/update`. */
fun Document.parseMangaCards(): List<MangaCard> = select("li.acgn-item").mapNotNull { it.toMangaCard() }

private fun Element.toMangaCard(): MangaCard? {
    val titleLink = selectFirst("h3.acgn-title a")
    val id = (titleLink ?: selectFirst("a.acgn-thumbnail"))?.absUrl("href")?.let(::mangaIdFromUrl) ?: return null
    val title = titleLink?.textOrNull() ?: return null
    return MangaCard(
        id = id,
        title = title,
        thumbnailUrl = selectFirst("a.acgn-thumbnail img")?.imageUrl(),
    )
}

fun Document.parseMangaDetails(mangaId: String): MangaDetails {
    val title = selectFirst(".acgn-model-detail-frontcover h1.title")?.textOrNull()
        ?: selectFirst("h1.title")?.textOrNull()
        ?: throw Exception("Missing manga title")
    val statusValue = select(".sort span").firstNotNullOfOrNull { span ->
        if (span.ownText().contains("状态")) span.selectFirst("em.num")?.text()?.trim() else null
    }
    val genre = select(".tags .item a").map { it.text() }.filter { it.isNotEmpty() }
    return MangaDetails(
        id = mangaId,
        title = title,
        status = parseStatus(statusValue.orEmpty()),
        genre = genre.joinToString().takeIf { it.isNotEmpty() },
        description = selectFirst("#js_comciDesc .desc-content")?.textOrNull()
            ?: selectFirst(".desc-content")?.textOrNull(),
        thumbnailUrl = selectFirst(".detail-cover .thumb")?.imageUrl()
            ?: selectFirst(".detail-cover img")?.imageUrl(),
    )
}

fun parseStatus(status: String): SManga.Status {
    val value = status.lowercase().trim()
    return when {
        value.contains("完结") || value.contains("完結") || value.contains("完本") -> SManga.Status.COMPLETED
        value.contains("连载") || value.contains("連載") -> SManga.Status.ONGOING
        else -> SManga.Status.UNKNOWN
    }
}

fun Document.parseChapters(): List<ChapterData> = select("#j_chapter_list li.item").mapNotNull { item ->
    val link = item.selectFirst("a[href]") ?: return@mapNotNull null
    val chapterId = item.attrOrNull("data-chapter")
        ?: link.absUrl("href").substringAfterLast('/').removeSuffix(".html").takeIf { it.isNotBlank() }
        ?: return@mapNotNull null
    val name = item.selectFirst("p.name")?.textOrNull()
        ?: link.attrOrNull("title")
        ?: link.textOrNull()
        ?: return@mapNotNull null
    ChapterData(id = chapterId, name = name)
}
    // Site lists chapters ascending; the app wants newest first.
    .asReversed()

fun Document.parsePages(): List<Page> = select("#img-box .acgn-reader-chapter__item img").mapIndexedNotNull { index, img ->
    img.imageUrl()?.let { Page(index, imageUrl = it) }
}

private fun Element.imageUrl(): String? = attrOrNull("data-src")?.takeUnless { it.isPlaceholder() }
    ?: attrOrNull("src")?.takeUnless { it.isPlaceholder() }
    ?: attrOrNull("style")?.let(::backgroundImageUrl)

private fun String.isPlaceholder(): Boolean = contains("loading", ignoreCase = true) || contains("ae01.alicdn.com", ignoreCase = true) || endsWith(".gif", ignoreCase = true)

fun backgroundImageUrl(style: String): String? = BACKGROUND_URL_REGEX.find(style)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

private val BOOK_ID_REGEX = Regex("""/books?/(\d+)""")
private val BACKGROUND_URL_REGEX = Regex("""url\(\s*['"]?([^'")]+)['"]?\s*\)""")
