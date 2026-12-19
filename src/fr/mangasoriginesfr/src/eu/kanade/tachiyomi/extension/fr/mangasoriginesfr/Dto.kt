package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.array
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl

// Webnovels have text chapters, which can't be read in the app
private const val WEBNOVEL = "webnovel"

@Serializable
class CatalogueDto(
    val base: String,
    val types: List<String>,
    private val genres: List<List<JsonPrimitive>>,
    @SerialName("s") private val entries: List<
        @Serializable(EntrySerializer::class)
        EntryDto,
        >,
) {
    val genreSlugs get() = genres.map { it[1].content }

    val comics get() = entries.filter { types.getOrNull(it.type) != WEBNOVEL }

    // Leaves out the genres only webnovels have
    val comicGenres: List<GenreDto>
        get() {
            val used = comics.flatMapTo(HashSet()) { it.genres }
            return genres.filterIndexed { index, _ -> index in used }.map { GenreDto(it[0].content, it[1].content) }
        }
}

@Serializable
class EntryDto(
    val title: String,
    private val slug: String,
    private val cover: String,
    val type: Int,
    val genres: List<Int>,
    val weekViews: Int,
    val views: Int,
    val rating: Double,
    val completed: Int,
    val chapterCount: Int,
    val updatedAt: Long,
    val altNames: String,
) {
    fun toSManga(base: HttpUrl) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = base.resolve(cover)?.toString(),
    )
}

// Catalogue entries are positional arrays
object EntrySerializer : JsonTransformingSerializer<EntryDto>(EntryDto.serializer()) {
    override fun transformDeserialize(element: JsonElement) = buildJsonObject {
        val tuple = element.array
        put("title", tuple[1])
        put("slug", tuple[2])
        put("cover", tuple[3])
        put("type", tuple[5])
        put("genres", tuple[6])
        put("weekViews", tuple[7])
        put("views", tuple[8])
        put("rating", tuple[9])
        put("completed", tuple[10])
        put("chapterCount", tuple[11])
        put("updatedAt", tuple[12])
        put("altNames", tuple[13])
    }
}

@Serializable
class SeriesResponseDto(
    @SerialName("s") val series: SeriesDto,
    @SerialName("proches") private val related: List<RelatedDto>,
) {
    fun relatedComics(baseUrl: HttpUrl) = related.filter { it.type != WEBNOVEL }.map { it.toSManga(baseUrl) }
}

@Serializable
class RelatedDto(
    @SerialName("t") private val title: String,
    private val slug: String,
    @SerialName("c") private val cover: String,
    @SerialName("y") val type: String,
) {
    fun toSManga(baseUrl: HttpUrl) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = baseUrl.resolve(cover)?.toString(),
    )
}

@Serializable
class SeriesDto(
    @SerialName("t") private val title: String,
    @SerialName("couv") private val cover: String,
    private val type: String,
    private val genres: List<GenreDto>,
    @SerialName("auteurs") private val authors: List<String>,
    @SerialName("artistes") private val artists: List<String>,
    @SerialName("statut") private val status: String,
    @SerialName("note") private val rating: Double,
    @SerialName("annee") private val year: String,
    private val synopsis: String,
    @SerialName("autres") private val altNames: String,
    @SerialName("chapitres") val chapters: List<ChapterDto>,
) {
    fun toSManga(url: String, baseUrl: HttpUrl) = SManga(
        url = url,
        title = title,
        thumbnailUrl = baseUrl.resolve(cover)?.toString(),
        author = authors.joinToString().ifEmpty { null },
        artist = artists.joinToString().ifEmpty { null },
        status = when (status) {
            "on-going" -> SManga.Status.ONGOING
            "end", "completed" -> SManga.Status.COMPLETED
            "canceled" -> SManga.Status.CANCELLED
            "on-hold" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .description(synopsis.replace("\r\n", "\n"))
            .build(),
        // Titles are separated by commas, which titles contain too, or by "|" or ";"
        altTitles = altNames.split('|', ';'),
        rating = SManga.Rating.of(rating, max = 5),
        extraInfo = listOf(SManga.ExtraInfo("Année", year)),
        genres = (genres.map { it.name } + type.replaceFirstChar { it.uppercase() })
            .filter(String::isNotBlank)
            .distinct(),
        originalLanguage = when (type.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
    )
}

@Serializable
class GenreDto(
    @SerialName("nom") val name: String,
    val slug: String,
)

@Serializable
class ChapterDto(
    @SerialName("nom") private val name: String,
    @SerialName("ext") private val subtitle: String,
    private val slug: String,
    private val date: Long,
    @SerialName("vig") private val thumbnail: String,
) {
    fun toSChapter(mangaSlug: String, baseUrl: HttpUrl) = SChapter(
        url = "$mangaSlug/$slug",
        name = if (subtitle.isBlank()) name else "$name - $subtitle",
        dateUpload = date * 1000,
        thumbnail = thumbnail.takeIf(String::isNotEmpty)?.let {
            SChapter.Thumbnail(baseUrl.resolve(it)!!.toString(), THUMBNAIL_ASPECT_RATIO)
        },
    )
}

// The site's chapter thumbnails are all 288x196
private const val THUMBNAIL_ASPECT_RATIO = 288.0 / 196.0

@Serializable
class ReaderDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    @SerialName("u") val url: String,
)
