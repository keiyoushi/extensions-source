package eu.kanade.tachiyomi.extension.uk.faust

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

// ============================== Utilities ===============================
private fun mangaType(type: String?): String = when (type) {
    "Manga" -> "Манґа"
    "Manhwa" -> "Манхва"
    "Manhua" -> "Маньхва"
    "Oneshot" -> "Ваншот"
    "Webcomic" -> "Вебкомікс"
    "Doujinshi" -> "Доджінші"
    "Extra" -> "Екстра"
    "Comics" -> "Комікс"
    "Malyopys" -> "Мальопис"
    else -> "ЧЗХ"
}

private fun ageBracket(type: String?): String? = when (type) {
    "FitForAll" -> "0+"
    "ThirteenPlus" -> "13+"
    "SixteenPlus" -> "16+"
    "AdultsOnly" -> "18+"
    else -> null
}

// ============================== Search ===============================
@Serializable
class SearchRequestBody(
    var searchQuery: String? = null,
    var page: Int? = null,
    var pageSize: Int = 30,
    var sortBy: String? = null,
    var mangaType: String? = null,
    var translationStatus: String? = null,
    var publicationStatus: String? = null,
    var ageBracket: String? = null,
    var yearFrom: String? = null,
    var yearTo: String? = null,
    var minChapters: String? = null,
    var maxChapters: String? = null,
    var genreIds: JsonArray? = null,
    var excludeGenreIds: JsonArray? = null,
    var tagIds: JsonArray? = null,
    var excludeTagIds: JsonArray? = null,
)

// ============================== DTO ===============================
@Serializable
class SearchResponseDto(
    val page: Int = 0,
    val totalPages: Int = 0,
    val titles: List<SearchResponseTitlesDto>,
)

@Serializable
class SearchResponseTitlesDto(
    private val name: String,
    private val slug: String,
    private val coverImageUrl: String,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = name
        thumbnailUrl = coverImageUrl
    }
}

@Serializable
class SMangaDto(
    private val name: String,
    private val coverImageUrl: String,
    private val description: String? = null,
    private val slug: String,
    private val artists: List<Person>? = null,
    private val authors: List<Person>? = null,
    private val mangaType: String? = null,
    private val ageBracket: String? = null,
    private val tags: List<Tags>? = null,
    private val genres: List<Tags>? = null,
    private val translationStatus: String? = null,
    private val averageRating: Float? = 0.0F,
    private val bookmarksCount: Int? = 0,
    private val englishName: String? = "",
    private val votesCount: Int? = 0,
    private val volumes: List<VolumesListDto>? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = name
        thumbnailUrl = coverImageUrl
        description = this@SMangaDto.description
        altTitles = listOfNotNull(englishName)
        rating = SManga.Rating.of(averageRating, max = 5, votes = votesCount).takeIf { (votesCount ?: 0) > 0 }
        stats = SManga.Stats(followers = bookmarksCount?.toLong())
        artist = artists?.joinToString { "${it.firstName} ${it.lastName}".trim() }?.takeIf { it.isNotBlank() }
        author = authors?.joinToString { "${it.firstName} ${it.lastName}".trim() }?.takeIf { it.isNotBlank() }
        genres = buildList {
            ageBracket(ageBracket)?.let { add(it) }
            add(mangaType(mangaType))
            this@SMangaDto.genres?.map { it.name }?.let { addAll(it) }
            tags?.map { it.name }?.let { addAll(it) }
        }
        originalLanguage = when (mangaType?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (translationStatus) {
            "Inactive" -> SManga.Status.CANCELLED
            "Translated" -> SManga.Status.COMPLETED
            "Active" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
    }
    fun makeSChapters(mangaSlug: String) = volumes.orEmpty().flatMap {
        it.chapters.map { chapter ->
            chapter.toSChapter(mangaSlug, ageBracket)
        }
    }
}

@Serializable
class Person(
    val firstName: String? = null,
    val lastName: String? = null,
)

@Serializable
class Tags(
    val name: String,
)

@Serializable
class VolumesListDto(
    val chapters: List<ChaptersListDto>,
)

@Serializable
class ChaptersListDto(
    private val name: String,
    private val slug: String,
    private val volumeOrder: Float,
    private val number: Float,
    private val updatedDate: String? = null,
    private val createdDate: String? = null,
    private val translationTeams: List<Tags>? = emptyList(),
) {
    fun toSChapter(mangaSlug: String, ageBracket: String?) = SChapter.create().apply {
        val vol = volumeOrder.toString().removeSuffix(".0")
        val chp = this@ChaptersListDto.number.toString().removeSuffix(".0")
        val time = updatedDate ?: createdDate ?: ""
        name = when {
            this@ChaptersListDto.name.contains("Розділ") -> "Том $vol ${this@ChaptersListDto.name}"
            else -> "Том $vol Розділ $chp ${this@ChaptersListDto.name}"
        }
        url = "$slug/$mangaSlug"
        dateUpload = Instant.parseOrNull(time)?.toEpochMilliseconds() ?: 0L
        chapterNumber = this@ChaptersListDto.number
        scanlators = translationTeams?.map { it.name }.orEmpty()
        memo = buildJsonObject {
            put("age", ageBracket)
        }
    }
}

@Serializable
class ChapterResponseList(
    val pages: List<ResponseImagesList>,
)

@Serializable
class ResponseImagesList(
    val blobName: String,
    val pageNumber: Int,
)

// ============================== Filters DTO ===============================
@Serializable
class GenreListPageDto(
    val items: List<GenreDto>,
)

@Serializable
class GenreDto(
    val id: String,
    val name: String,
)

@Serializable
class FiltersDto(
    val genres: List<Pair<String, String>>? = emptyList(),
    val tags: List<Pair<String, String>>? = emptyList(),
)
