package eu.kanade.tachiyomi.extension.tr.mikrokosmosfansub

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
private val zone = ZoneId.of("Europe/Istanbul")

private val SIZE_REGEX = Regex("""(?<=[/=])s\d+(?=/[^/]+$|$)""")

// Some chapters list links that aren't images
private val NOT_IMAGES = listOf("https://imgbox.com/", "http://www.w3.org/")

@Serializable
class SeriesListDto(
    val data: List<SeriesDto>,
)

@Serializable
class SeriesDto(
    val slug: String,
    val title: String,
    val type: String,
    val status: String?,
    val rating: Float = 0f,
    val isDraft: Boolean = false,
    val updatedAt: String?,
    private val coverImage: String?,
    private val bannerImage: String?,
    private val synopsis: String?,
    private val genres: List<String> = emptyList(),
    private val author: String?,
    private val artist: String?,
    private val is18Plus: Boolean = false,
    private val releaseDay: String?,
    private val releaseYear: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverImage,
        // One series has its banner inlined as data
        banner = bannerImage?.takeIf { it.startsWith("http") },
        artist = artist,
        author = author,
        status = when (status) {
            "Devam Ediyor" -> SManga.Status.ONGOING
            "Tamamlandı" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        contentRating = if (is18Plus) SManga.ContentRating.Adults else null,
        rating = SManga.Rating.of(rating, max = 10),
        description = toDescription(),
        // The API has the same genre as "BL" and "Bl"
        genres = (listOf(type) + genres).distinctBy(String::lowercase),
        extraInfo = listOf(
            SManga.ExtraInfo("Çıkış Yılı", releaseYear?.takeUnless { it == "Bilinmiyor" }),
            SManga.ExtraInfo("Yayın Günü", releaseDay),
        ),
        initialized = true,
    )

    // One series has a whole Blogger post in place of its summary
    private fun toDescription(): String? {
        synopsis ?: return null
        val summary = Jsoup.parseBodyFragment(synopsis).selectFirst("#synopsis")
        return MarkdownDescription.Builder()
            .run { if (summary != null) description(summary) else description(synopsis) }
            .build()
    }
}

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Double,
    val publishedDate: String?,
    private val title: String,
    private val specialTag: String?,
    private val images: List<String> = emptyList(),
) {
    fun toSChapter(slug: String) = SChapter(
        url = "$slug/$id",
        name = title,
        number = number,
        dateUpload = dateFormat.tryParseDate(publishedDate, zone),
        note = specialTag?.ifBlank { null },
    )

    fun toPages() = images
        .filterNot { url -> NOT_IMAGES.any(url::startsWith) }
        .mapIndexed { index, url -> Page(index, imageUrl = url.replace(SIZE_REGEX, "s0")) }
}
