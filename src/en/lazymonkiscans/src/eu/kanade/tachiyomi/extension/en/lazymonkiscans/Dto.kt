package eu.kanade.tachiyomi.extension.en.lazymonkiscans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.longOrNull
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

@Serializable
class MangaDto(
    val title: String,
    val coverUrl: String?,
    private val description: String?,
    val genres: List<String> = emptyList(),
    private val status: String?,
    private val ratingAvg: Double?,
    private val ratingCount: Int?,
    val views: Long = 0,
    private val createdAt: JsonPrimitive?,
) {
    val createdAtMillis: Long get() = createdAt.toMillis()

    fun toSManga(id: String, coverUrl: String?) = SManga.create().apply {
        url = "/?view=manga&manga=$id"
        title = this@MangaDto.title
        thumbnailUrl = coverUrl
    }

    fun toSMangaDetails(id: String, coverUrl: String?) = toSManga(id, coverUrl).apply {
        val ratings = ratingCount ?: 0
        description = MarkdownDescription.Builder()
            .rating(ratingAvg?.takeIf { ratings > 0 }, max = 5, votes = ratings)
            .description(this@MangaDto.description)
            .build()
        genre = this@MangaDto.genres.joinToString().ifEmpty { null }
        status = when (this@MangaDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }
}

// Chapter numbers are stored as integers, doubles (NaN for a one-shot) or strings
@Serializable
class ChapterDto(
    val mangaId: String,
    private val number: JsonPrimitive?,
    private val chapterNumber: JsonPrimitive?,
    private val title: String?,
    private val type: String?,
    private val createdAt: JsonPrimitive?,
) {
    val createdAtMillis: Long get() = createdAt.toMillis()

    // The site lists a series' chapters by this number, highest first
    val listOrder: Float get() = chapterNumber?.content?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f

    fun toSChapter(id: String) = SChapter.create().apply {
        val numberText = listOf(this@ChapterDto.number, this@ChapterDto.chapterNumber).firstNotNullOfOrNull { value -> value?.content?.takeIf { it.toFloatOrNull()?.isFinite() == true } }
        url = "/?view=reader&manga=$mangaId&chapter=$id"
        name = listOfNotNull(numberText?.let { "Chapter $it" }, title?.ifEmpty { null }).joinToString(": ").ifEmpty { "Chapter" }
        numberText?.let { chapterNumber = it.toFloat() }
        dateUpload = createdAtMillis
        scanlator = if (type == "mtl") "MTL" else null
    }
}

@Serializable
class ChapterPagesDto(
    private val pages: List<JsonElement> = emptyList(),
    val source: String?,
    val externalId: String?,
) {
    // A page is its image url, or a map holding it
    val imageUrls: List<String>
        get() = pages.mapNotNull { page -> if (page is JsonObject) page.getStringOrNull("imageUrl") else page.stringOrNull }
}

@Serializable
class AtHomeDto(
    private val baseUrl: String,
    private val chapter: AtHomeChapterDto,
) {
    val imageUrls: List<String> get() = chapter.data.map { "$baseUrl/data/${chapter.hash}/$it" }
}

@Serializable
class AtHomeChapterDto(
    val hash: String,
    val data: List<String>,
)

// createdAt is an epoch-millis integer or an RFC 3339 string
private fun JsonPrimitive?.toMillis(): Long = this?.longOrNull ?: Instant.tryParse(this?.stringOrNull)
