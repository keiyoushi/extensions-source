package eu.kanade.tachiyomi.extension.all.kaktustoon

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val slug: String,
    private val name: String,
    private val description: String?,
    @SerialName("cover_url") private val coverUrl: String?,
    @SerialName("alt_names") private val altNames: List<String>,
    @SerialName("search_names") private val searchNames: List<String>,
    private val chapters: List<ChapterDto>?,
) {
    fun matches(normalizedQuery: String): Boolean = (altNames + searchNames + name).any { normalizedQuery in it.normalize() }

    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = name,
        altTitles = (altNames + searchNames).distinct() - name,
        thumbnailUrl = coverUrl?.let { resizedCover(baseUrl + it) },
        description = MarkdownDescription.Builder().description(description).build(),
        readingMode = SManga.ReadingMode.LongStrip,
    )

    fun toSChapterList(label: String): List<SChapter> = chapters!!.asReversed().map { it.toSChapter(slug, label) }
}

@Serializable
class ChapterDto(
    private val slug: String,
    private val number: String,
    @SerialName("ilk_yayin") private val firstPublished: String?,
) {
    fun toSChapter(seriesSlug: String, label: String) = SChapter(
        url = "$seriesSlug/$slug",
        name = "$label $number",
        number = number.toDoubleOrNull() ?: Double.NaN,
        dateUpload = Instant.tryParse(firstPublished),
    )
}

@Serializable
class ChapterPagesDto(
    private val id: String,
    private val pages: List<PageDto>,
) {
    fun toPageList(baseUrl: String): List<Page> = pages
        .flatMap { it.imageUrls("$baseUrl/media/chapters/$id") }
        .mapIndexed { index, url -> Page(index, imageUrl = url) }
}

@Serializable
class PageDto(
    private val index: Int,
    private val media: MediaDto,
) {
    fun imageUrls(chapterUrl: String): List<String> {
        // "tr" is the translated page in every language; pages without dialogue only have the original
        val (version, image) = media.translated?.let { "tr" to it } ?: ("src" to media.source)
        val tiles = image.tiles?.count ?: 0
        // The site shows a page it hasn't cut into tiles yet as one image
        if (tiles == 0) return listOf("$chapterUrl/$version/$index?v=${image.version}")
        // b=w is what the site's reader sends, answered with webp
        return List(tiles) { "$chapterUrl/tile/$version/$index/$it?v=${image.version}&b=w" }
    }
}

@Serializable
class MediaDto(
    @SerialName("tr") val translated: ImageDto?,
    @SerialName("src") val source: ImageDto,
)

@Serializable
class ImageDto(
    @SerialName("ver") val version: String,
    val tiles: TilesDto?,
)

@Serializable
class TilesDto(val count: Int)

/** Largest width the site resizes covers to. */
fun resizedCover(url: String): String = url.toHttpUrl().newBuilder().setQueryParameter("w", "640").build().toString()

private val diacriticsRegex = Regex("""\p{Mn}+""")

/** Ignores case and accents, as the site's search does. */
fun String.normalize(): String = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(diacriticsRegex, "")
    .replace('ı', 'i')
