package eu.kanade.tachiyomi.extension.fr.mangaskai

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.array
import keiyoushi.utils.int
import keiyoushi.utils.long
import keiyoushi.utils.string
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer

@Serializable
class CatalogueDto(
    private val base: String,
    private val types: List<String>,
    private val genres: List<JsonArray>,
    @SerialName("s") private val series: List<JsonArray>,
) {
    val genreNames get() = genres.map { it[0].string }

    // Webnovels are text only.
    fun entries(): List<CatalogueEntry> {
        val base = base.toHttpUrl()
        val genres = genreNames

        return series.map { CatalogueEntry(it, base, types, genres) }
            .filter { it.type != "webnovel" }
    }
}

/** The catalogue sends each series as an array, read by position. */
class CatalogueEntry(row: JsonArray, base: HttpUrl, types: List<String>, genreNames: List<String>) {
    private val title = row[1].string
    private val slug = row[2].string
    private val cover = base.resolve(row[3].string)?.toString()
    private val altTitles = row[13].string

    val type = types.getOrNull(row[5].int)
    val genres = row[6].array.map { genreNames[it.int] }
    val weeklyViews = row[7].int
    val views = row[8].int
    val rating = row[9].jsonPrimitive.double
    val isCompleted = row[10].int == 1
    val chapterCount = row[11].int
    val updatedAt = row[12].long

    // The line break sorts a title before the longer ones it starts.
    val searchKey by lazy { "$title\n$altTitles".toSearchKey() }

    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = cover,
    )
}

fun String.toSearchKey() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(DIACRITICS, "")
    .replace(PUNCTUATION, " ")

@Serializable
class SeriesResponse(
    @SerialName("s") val series: SeriesDto,
)

@Serializable
class SeriesDto(
    @SerialName("t") private val title: String,
    private val slug: String,
    @SerialName("couv") private val cover: String,
    private val type: String,
    private val genres: List<GenreDto>,
    @SerialName("auteurs") private val authors: List<String>,
    @SerialName("artistes") private val artists: List<String>,
    @SerialName("statut") private val status: String?,
    private val synopsis: String?,
    @SerialName("autres") private val altTitles: String?,
    @SerialName("chapitres") private val chapters: List<ChapterDto>,
) {
    fun toSManga(baseUrl: HttpUrl) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = baseUrl.resolve(cover)?.toString(),
        author = authors.joinToString(),
        artist = artists.joinToString(),
        status = when (status) {
            "on-going" -> SManga.Status.ONGOING
            "end", "completed" -> SManga.Status.COMPLETED
            "on-hold" -> SManga.Status.ON_HIATUS
            "canceled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .field("Noms alternatifs", altTitles)
            .build(),
        genres = genres.map { it.name }
            .plus(type.replaceFirstChar(Char::uppercase))
            .filter(String::isNotEmpty)
            .distinct(),
    )

    fun toSChapters(baseUrl: HttpUrl) = chapters.map { it.toSChapter(slug, baseUrl) }
}

@Serializable
class GenreDto(
    @SerialName("nom") val name: String,
)

@Serializable
class ChapterDto(
    @SerialName("nom") private val name: String,
    @SerialName("ext") private val subtitle: String?,
    private val slug: String,
    private val date: Long,
    @SerialName("vig") private val thumbnail: String?,
) {
    fun toSChapter(seriesSlug: String, baseUrl: HttpUrl) = SChapter(
        url = "$seriesSlug/$slug",
        name = if (subtitle.isNullOrBlank()) name else "$name - $subtitle",
        dateUpload = date * 1000,
        thumbnail = thumbnail?.takeIf(String::isNotEmpty)
            ?.let { SChapter.Thumbnail(baseUrl.resolve(it).toString(), 288.0 / 196) },
    )
}

@Serializable
class PagesDto(
    private val pages: List<PageDto>,
) {
    fun toPages(baseUrl: HttpUrl) = pages.mapIndexed { index, page ->
        Page(index, imageUrl = baseUrl.resolve(page.url).toString())
    }
}

@Serializable
class PageDto(
    @SerialName("u") val url: String,
)

private val DIACRITICS = Regex("""\p{Mn}+""")

// Keeps the line break that searchKey sorts by.
private val PUNCTUATION = Regex("""[^\p{L}\p{N}\n]+""")
