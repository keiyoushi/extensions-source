package eu.kanade.tachiyomi.extension.pt.roxinha

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class ErrorDto(
    val error: String?,
)

@Serializable
class SearchResponseDto(
    val mangas: List<MangaDto>,
    val hasMore: Boolean,
)

@Serializable
class MangaDto(
    private val id: Int,
    private val title: String,
    private val cover: String?,
    private val author: String?,
    private val description: String?,
    private val status: String?,
    private val genres: String?,
    private val type: String?,
    @SerialName("title_original") private val titleOriginal: String?,
    @SerialName("alt_titles") private val altTitles: String?,
    private val chapters: List<ChapterDto>?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id.toString(),
        title = title,
        thumbnailUrl = cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() },
        author = author,
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
        altTitles = altTitleList(),
        genres = listOfNotNull(type) + genres?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        status = when (status?.trim()?.lowercase()) {
            "ongoing", "publishing", "currently_publishing", "em_andamento", "em andamento", "lancamento", "lançamento" -> SManga.Status.ONGOING
            "completed", "complete", "finished", "finished_publishing", "completo" -> SManga.Status.COMPLETED
            "cancelled", "canceled", "discontinued", "cancelado" -> SManga.Status.CANCELLED
            "dropped", "dropado" -> SManga.Status.DROPPED
            "hiatus", "on_hiatus", "hiato" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
    )

    // Port of the site's alt-title rule
    private fun altTitleList(): List<String> {
        val parsed = when {
            altTitles.isNullOrEmpty() -> emptyList()
            else -> altTitles.parseJsonList() ?: altTitles.split('\n', '|', ';')
        }
        return (listOfNotNull(titleOriginal) + parsed)
            .map { it.replace(WHITESPACE, " ").trim() }
            .filterNot { it.equals(title, ignoreCase = true) }
            .distinctBy { it.lowercase() }
    }

    private fun String.parseJsonList(): List<String>? = try {
        parseAs<List<String?>>().filterNotNull()
    } catch (_: SerializationException) {
        null
    }

    fun toSChapters(): List<SChapter> = chapters.orEmpty().map { it.toSChapter() }.reversed()
}

@Serializable
class ChapterDto(
    private val id: Int,
    private val chapterNumber: Float?,
    private val title: String?,
    private val createdAt: String?,
) {
    fun toSChapter() = SChapter(
        url = id.toString(),
        name = title?.takeIf { it.isNotEmpty() && it.toDoubleOrNull() == null }
            ?: "Capítulo ${chapterNumber?.toString()?.removeSuffix(".0").orEmpty()}".trim(),
        chapterNumber = chapterNumber ?: -1f,
        dateUpload = Instant.tryParse(createdAt),
    )
}

@Serializable
class TicketDto(
    val ticket: String,
)

@Serializable
class ChapterDetailsDto(
    private val pages: List<String>,
) {
    fun toPages(baseUrl: String): List<Page> = pages.mapIndexed { index, url ->
        Page(index, imageUrl = baseUrl.toHttpUrl().resolve(url)!!.toString())
    }
}

private val WHITESPACE = Regex("""\s+""")
