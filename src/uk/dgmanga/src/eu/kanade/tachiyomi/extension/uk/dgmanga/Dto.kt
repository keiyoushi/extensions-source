package eu.kanade.tachiyomi.extension.uk.dgmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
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
    private val type: String?,
) {
    fun toSManga(ignoredGenres: Set<String>): SManga? {
        // Hide manga by genres in Settings
        if (ignoredGenres.isNotEmpty()) {
            if (this@SearchResponseTitlesDto.genres.any { it in ignoredGenres }) return null
        }
        // hide novels
        if (type == "novel") return null

        return SManga(
            url = id,
            title = title,
            thumbnailUrl = cover,
        )
    }
}

@Serializable
class SMangaDto(
    @SerialName("_id") private val id: String,
    private val title: String,
    private val cover: String,
    private val alternativeTitles: Array<String>? = emptyArray<String>(),
    private val description: String?,
    private val type: String?,
    @SerialName("translation_status") private val translationStatus: String?,
    private val genres: Array<String>?,
    private val tags: Array<String>?,
    private val authorRef: List<SMangaStaffDto>?,
    private val illustratorRef: List<SMangaStaffDto>?,
    private val ageRating: String?,
    private val rating: Int?,
    private val views: Int?,
    private val likes: List<String>? = emptyList(),
    private val bookmarkCount: Int?,
    @SerialName("background_cover") private val background: String?,
    @SerialName("title_status") private val status: String,
    private val totalChapters: Int? = 0,
    private val chapters: Int? = 0,
    private val englishTitle: String?,
    private val originalTitle: String?,
) {
    fun toSManga(): SManga = SManga(
        url = id,
        title = title,
        thumbnailUrl = cover,
        description = description?.escapeMarkdown(),
        altTitles = listOfNotNull(englishTitle, originalTitle) + alternativeTitles?.toList().orEmpty(),
        author = authorRef?.joinToString { it.name.toString() }?.takeIf { it.isNotBlank() },
        artist = illustratorRef?.joinToString { it.name.toString() }?.takeIf { it.isNotBlank() },
        genres = buildList {
            ageRating?.let { add(it) }
            add(mangaType(type))
            this@SMangaDto.genres?.map { it }?.let { addAll(it) }
            tags?.map { it }?.let { addAll(it) }
        },
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            "western" -> "en"
            "мальописи" -> "uk"
            else -> null
        },
        status = when (translationStatus) {
            "Покинуто" -> SManga.Status.DROPPED
            "Завершено" -> SManga.Status.COMPLETED
            "Перекладається" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        },
        rating = SManga.Rating.of(rating, max = 5),
        stats = SManga.Stats(
            views = views?.toLong(),
            likes = likes?.count()?.toLong(),
            followers = bookmarkCount?.toLong(),
        ),
        banner = background?.takeIf(String::isNotEmpty),
        extraInfo = listOf(
            SManga.ExtraInfo("Статус тайтлу", status),
            SManga.ExtraInfo("Прогрес перекладу", "$chapters/$totalChapters"),
        ),
    )
}

@Serializable
class SMangaStaffDto(
    val name: String?,
)

@Serializable
class ChapterResponseDto(
    @SerialName("_id") val id: String,
    private val title: String,
    private val chapterNumber: Double,
    private val volumeNumber: Int,
    private val chapterName: String?,
    private val createdAt: String?,
    private val updatedAt: String?,
    private val teams: List<SMangaStaffDto>?,
    private val likeCount: Int?,
    private val views: Int?,
) {
    fun toSChapter(): SChapter {
        val vol = volumeNumber.toString().removeSuffix(".0")
        val num = chapterNumber.toString().removeSuffix(".0")
        val time = createdAt ?: updatedAt ?: ""
        return SChapter(
            name = "Том $vol Розділ $num ${chapterName ?: ""}",
            url = "$id/$num/$title",
            dateUpload = Instant.parseOrNull(time)?.toEpochMilliseconds() ?: 0L,
            volume = volumeNumber,
            number = chapterNumber,
            scanlators = teams?.mapNotNull { it.name }.orEmpty(),
            stats = SChapter.Stats(views = views?.toLong(), likes = likeCount?.toLong()),
        )
    }
}

@Serializable
class PagesList(
    val pages: List<String>,
)
