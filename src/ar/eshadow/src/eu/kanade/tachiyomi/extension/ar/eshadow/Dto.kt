package eu.kanade.tachiyomi.extension.ar.eshadow

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Collator
import java.util.Locale
import kotlin.time.Instant

@Serializable
class MangaList(
    private val items: List<Manga>,
) {
    fun sorted(order: String) = when (order) {
        "popular" -> items.sortedByDescending { it.reads }
        "rating" -> items.sortedByDescending { it.rating }
        "title" -> items.sortedWith(compareBy(Collator.getInstance(Locale.forLanguageTag("ar"))) { it.title })
        else -> items
    }
}

@Serializable
class MangaDetails(
    val manga: Manga,
)

@Serializable
class Manga(
    private val id: String,
    private val slug: String,
    val title: String,
    private val altTitles: List<String>,
    private val description: String?,
    private val cover: String?,
    private val header: String?,
    private val status: String?,
    private val type: String?,
    private val genres: List<String>,
    private val author: String?,
    private val artist: String?,
    val rating: Double,
    val reads: Long,
    private val chapters: List<Chapter>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id,
        title = title.trim(),
        altTitles = altTitles - title,
        thumbnailUrl = cover?.let { resizedImage(baseUrl, it, 560) },
        banner = header?.takeIf { it != cover }?.let { resizedImage(baseUrl, it, 1400) },
        artist = artist?.takeIfName(),
        author = author?.takeIfName(),
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        rating = SManga.Rating.of(rating.takeIf { it > 0 }, 10),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = genres.flatMap { it.split('،') }.map { it.trim() } + listOfNotNull(
            when (type) {
                "manga" -> "مانجا"
                "manhwa" -> "مانهوا"
                "manhua" -> "مانها"
                else -> null
            },
        ),
        stats = SManga.Stats(views = reads),
        memo = buildJsonObject { put("slug", slug) },
    )

    fun toSChapterList() = chapters.map { it.toSChapter(slug) }

    // The original covers weigh up to 10 MB
    private fun resizedImage(baseUrl: String, path: String, width: Int) = "$baseUrl/api/img".toHttpUrl().newBuilder()
        .addQueryParameter("src", path)
        .addQueryParameter("w", width.toString())
        .addQueryParameter("q", "80")
        .toString()

    // Unnamed authors are "Unknown" or a dash
    private fun String.takeIfName() = trim().takeIf { it != "Unknown" && it.any(Char::isLetter) }
}

@Serializable
class ChapterDetails(
    val chapter: Chapter,
)

@Serializable
class Chapter(
    private val id: String,
    private val slug: String,
    private val number: Double,
    private val title: String?,
    private val language: String,
    private val publishedAt: String?,
    private val reads: Long,
    val pages: List<String>,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val isEnglish = language == "en"
        val label = number.toString().removeSuffix(".0")
        val prefix = if (isEnglish) "Chapter" else "الفصل"
        // An untitled chapter is titled "Chapter 12"
        val title = title?.trim()?.takeIf { it.isNotEmpty() && it != "Chapter $label" }

        return SChapter(
            url = id,
            name = listOfNotNull("$prefix $label", title).joinToString(" - "),
            number = number,
            dateUpload = Instant.tryParse(publishedAt),
            note = "EN".takeIf { isEnglish },
            stats = SChapter.Stats(views = reads),
            memo = buildJsonObject { put("slug", "$mangaSlug/$slug") },
        )
    }
}
