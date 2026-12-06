package eu.kanade.tachiyomi.extension.pt.lycantoons

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

@Serializable
class PopularResponse(
    private val data: List<SeriesDto>,
    private val pagination: PaginationDto? = null,
) {
    fun toMangasPage() = MangasPage(data.map { it.toSManga() }, pagination?.hasNext == true)
}

@Serializable
class SeriesDto(
    private val title: String,
    private val slug: String,
    private val coverUrl: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val description: String? = null,
    private val genre: List<String>? = null,
    private val status: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        title = this@SeriesDto.title
        url = "/series/$slug"
        thumbnailUrl = coverUrl
        author = this@SeriesDto.author?.takeIf { it.isNotBlank() && it != "-" }
        artist = this@SeriesDto.artist?.takeIf { it.isNotBlank() && it != "-" }
        genre = this@SeriesDto.genre?.takeIf { it.isNotEmpty() }
            ?.map { tagMapping[it] ?: it }
            ?.joinToString()
        description = this@SeriesDto.description
        status = parseStatus(this@SeriesDto.status)
        initialized = true
    }
}

@Serializable
class PaginationDto(
    val hasNext: Boolean? = null,
)

@Serializable
class SearchRequestBody(
    val limit: Int,
    val page: Int,
    val search: String,
    val seriesType: String,
    val status: String,
    val tags: List<String>,
)

@Serializable
class SearchResponse(
    private val series: List<SeriesDto>,
    private val pagination: SearchPaginationDto,
) {
    fun toMangasPage() = MangasPage(series.map { it.toSManga() }, pagination.hasNextPage)
}

@Serializable
class SearchPaginationDto(
    val hasNextPage: Boolean,
)

@Serializable
class ChapterResponse(
    val capitulos: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val numero: JsonElement,
    private val createdAt: String? = null,
    private val pageCount: Int? = null,
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        val numberString = numero.jsonPrimitive.content
        name = "Capítulo $numberString"
        url = "/series/$slug/$numberString" + (pageCount?.let { "?pages=$it" }.orEmpty())
        dateUpload = Instant.tryParse(createdAt)
        chapterNumber = numberString.toFloatOrNull() ?: -1f
    }
}

@Serializable
class ChapterIdDto(
    val capituloId: Int,
)

@Serializable
class PageList(
    val pages: List<String>,
)

private fun parseStatus(status: String?) = when (status?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    "cancelled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}
