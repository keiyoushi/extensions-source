package eu.kanade.tachiyomi.extension.ru.webfandom

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

class Dto

@Serializable
class Wrapper<T>(
    val count: Int,
    val results: List<T>,
)

@Serializable
class CatalogManga(
    private val slug: String,
    private val image: String,
    private val name: String,
) {
    fun toSManga(baseUrl: String): SManga = SManga(
        url = slug,
        thumbnailUrl = baseUrl.toHttpUrl().resolve(image)?.toString(),
        title = name,
    )
}

@Serializable
class SMangaDto(
    private val slug: String,
    private val image: String,
    private val name: String,
    private val description: String,
    @SerialName("publication_status") private val status: String,
    private val authors: List<FilterElement>,
    private val genres: List<FilterElement>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        thumbnailUrl = baseUrl.toHttpUrl().resolve(image)?.toString(),
        title = name,
        description = this@SMangaDto.description,
        author = authors.joinToString { it.name }.takeIf(String::isNotEmpty),
        genre = genres.joinToString { it.name }.takeIf(String::isNotEmpty),
        status = when (this@SMangaDto.status) {
            "FINISHED" -> SManga.Status.COMPLETED
            "CONTINUES" -> SManga.Status.ONGOING
            "FROZEN" -> SManga.Status.ON_HIATUS
            // "ANNOUNCE" - not implemented
            "NOT_TRANSLATOR" -> SManga.Status.CANCELLED
            "LICENSED" -> SManga.Status.LICENSED
            else -> SManga.Status.UNKNOWN
        },
    )
}

@Serializable
class ChapterResponseDto(
    private val slug: String,
    private val volume: Int,
    private val chapter: Float,
    @SerialName("date_create") private val date: String,
) {
    fun toSChapter(): SChapter = SChapter(
        url = slug,
        name = "Том $volume Глава ${chapter.toString().removeSuffix(".0")}",
        chapterNumber = chapter,
        dateUpload = Instant.tryParse(date),
    )
}

@Serializable
class PagesResponseDto(
    val content: List<PagesDto>,
)

@Serializable
class PagesDto(
    val number: Int,
    val image: String,
)

@Serializable
class FiltersDto(
    val genres: List<Pair<String, String>>? = emptyList(),
    val tags: List<Pair<String, String>>? = emptyList(),
    val categories: List<Pair<String, String>>? = emptyList(),
)

@Serializable
class FilterElement(
    val name: String,
    val slug: String,
)
