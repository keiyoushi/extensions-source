package eu.kanade.tachiyomi.extension.uk.dgmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

private fun mangaType(type: String?): String = when (type) {
    "manga" -> "Манґа"
    "manhwa" -> "Манхва"
    "manhua" -> "Маньхва"
    "western" -> "Вестерн"
    "Мальописи" -> "Мальопис"
    "novel" -> "Новела"
    else -> "ЧЗХ"
}

@Serializable
class CatalogResponseDto(
    val titles: List<SearchResponseTitlesDto>,
    val page: Int,
    val totalPages: Int,
)

@Serializable
class SearchResponseTitlesDto(
    @SerialName("_id") private val id: String,
    private val title: String,
    private val cover: String,
    private val genres: Array<String> = arrayOf(),
    private val type: String? = null,
) {
    fun toSManga(ignoredGenres: Set<String>): SManga? = SManga.create().apply {
        // Hide manga by genres in Settings
        if (ignoredGenres.isNotEmpty()) {
            if (this@SearchResponseTitlesDto.genres.any { it in ignoredGenres }) return null
        }
        // hide novels
        if (type == "novel") return null

        url = id
        title = this@SearchResponseTitlesDto.title
        thumbnailUrl = cover
    }
}

@Serializable
class SMangaDto(
    @SerialName("_id") private val id: String,
    private val title: String,
    private val cover: String,
    private val alternativeTitles: Array<String>? = emptyArray<String>(),
    private val description: String? = null,
    private val type: String? = null,
    @SerialName("translation_status") private val translationStatus: String? = null,
    private val genres: Array<String>? = null,
    private val tags: Array<String>? = null,
    private val authorRef: List<SMangaStaffDto>? = null,
    private val illustratorRef: List<SMangaStaffDto>? = null,
    private val ageRating: String? = null,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = id
        title = this@SMangaDto.title
        thumbnailUrl = cover
        description = this@SMangaDto.description
        altTitles = alternativeTitles?.toList().orEmpty()
        author = authorRef?.joinToString { it.name.toString() }?.takeIf { it.isNotBlank() }
        artist = illustratorRef?.joinToString { it.name.toString() }?.takeIf { it.isNotBlank() }
        genres = buildList {
            ageRating?.let { add(it) }
            add(mangaType(type))
            this@SMangaDto.genres?.map { it }?.let { addAll(it) }
            tags?.map { it }?.let { addAll(it) }
        }
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (translationStatus) {
            "Покинуто" -> SManga.Status.DROPPED
            "Завершено" -> SManga.Status.COMPLETED
            "Перекладається" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class SMangaStaffDto(
    val name: String? = null,
)

@Serializable
class ChapterResponseDto(
    @SerialName("_id") val id: String,
    private val title: String,
    private val chapterNumber: Float,
    private val volumeNumber: Int,
    private val chapterName: String? = null,
    private val createdAt: String? = null,
    private val updatedAt: String? = null,
    private val teams: List<SMangaStaffDto>? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        val vol = volumeNumber.toString().removeSuffix(".0")
        val num = this@ChapterResponseDto.chapterNumber.toString().removeSuffix(".0")
        val time = createdAt ?: updatedAt ?: ""
        name = "Том $vol Розділ $num ${chapterName ?: ""}"
        url = "$id/$num/$title"
        dateUpload = Instant.parseOrNull(time)?.toEpochMilliseconds() ?: 0L
        chapterNumber = this@ChapterResponseDto.chapterNumber
        scanlators = teams?.mapNotNull { it.name }.orEmpty()
    }
}

@Serializable
class PagesList(
    val pages: List<String>,
)
