package eu.kanade.tachiyomi.extension.uk.faust

import android.annotation.SuppressLint
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.tryParse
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
@SuppressLint("KeiNullDefault")
@Serializable
class SearchRequestBody(
    val searchQuery: String? = null,
    val page: Int,
    val pageSize: Int,
    var sortBy: String? = null,
    var mangaType: String? = null,
    var translationStatus: String? = null,
    var publicationStatus: String? = null,
    var ageBracket: String? = null,
    var yearFrom: String? = null,
    var yearTo: String? = null,
    var minChapters: String? = null,
    var maxChapters: String? = null,
    var teamId: String? = null,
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
    fun toSManga() = SManga(
        url = slug,
        title = name,
        thumbnailUrl = coverImageUrl,
    )
}

@Serializable
class SMangaDto(
    private val name: String,
    private val coverImageUrl: String,
    private val description: String?,
    private val slug: String,
    private val artists: List<Person>?,
    private val authors: List<Person>?,
    private val mangaType: String?,
    private val ageBracket: String?,
    private val tags: List<Tags>?,
    private val genres: List<Tags>?,
    private val translationStatus: String?,
    private val publicationStatus: String?,
    private val averageRating: Float? = 0.0F,
    private val bookmarksCount: Int?,
    private val englishName: String?,
    private val originalName: String?,
    private val additionalTitles: List<String> = emptyList(),
    private val votesCount: Int?,
    private val viewsCount: Int?,
    private val releasedChaptersCount: Int? = 0,
    private val translatedChaptersCount: Int? = 0,
    private val volumes: List<VolumesListDto>?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = name,
        thumbnailUrl = coverImageUrl,
        description = description?.escapeMarkdown(),
        altTitles = listOfNotNull(englishName, originalName) + additionalTitles,
        rating = SManga.Rating.of(averageRating, max = 5, votes = votesCount).takeIf { (votesCount ?: 0) > 0 },
        stats = SManga.Stats(followers = bookmarksCount?.toLong(), views = viewsCount?.toLong()),
        artist = artists?.joinToString { "${it.firstName} ${it.lastName}".trim() },
        author = authors?.joinToString { "${it.firstName} ${it.lastName}".trim() },
        genres = buildList {
            ageBracket(ageBracket)?.let { add(it) }
            add(mangaType(mangaType))
            this@SMangaDto.genres?.map { it.name }?.let { addAll(it) }
            tags?.map { it.name }?.let { addAll(it) }
        },
        originalLanguage = when (mangaType?.lowercase()) {
            "manga", "doujinshi" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            "comics" -> "en"
            "malyopys" -> "uk"
            else -> null
        },
        status = when (translationStatus) {
            "Inactive" -> SManga.Status.DROPPED
            "Translated" -> SManga.Status.COMPLETED
            "Active" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        },
        contentRating = when (ageBracket) {
            "FitForAll" -> SManga.ContentRating.Everyone
            "ThirteenPlus" -> SManga.ContentRating.Teen
            "SixteenPlus" -> SManga.ContentRating.Mature
            "AdultsOnly" -> SManga.ContentRating.Adults
            else -> null
        },
        extraInfo = listOf(
            SManga.ExtraInfo(
                "Статус тайтлу",
                when (publicationStatus) {
                    "Ongoing" -> "Триває"
                    "Paused" -> "Призупинено"
                    "Completed" -> "Закінчено"
                    "Hiatus" -> "Гіатус"
                    else -> "Невідомо"
                },
            ),
            SManga.ExtraInfo("Прогрес перекладу", "$translatedChaptersCount/$releasedChaptersCount"),
        ),
    )
    fun makeSChapters(mangaSlug: String) = volumes.orEmpty().flatMap {
        it.chapters.map { chapter ->
            chapter.toSChapter(mangaSlug, ageBracket)
        }
    }
}

@Serializable
class Person(
    val firstName: String?,
    val lastName: String?,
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
    private val volumeOrder: Double,
    private val number: Double,
    private val updatedDate: String?,
    private val createdDate: String?,
    private val likesCount: Int,
    private val viewsCount: Int,
    private val translationTeams: List<Tags>? = emptyList(),
) {
    fun toSChapter(mangaSlug: String, ageBracket: String?): SChapter {
        val vol = volumeOrder.toString().removeSuffix(".0")
        val chp = this@ChaptersListDto.number.toString().removeSuffix(".0")
        val time = createdDate ?: updatedDate ?: ""
        return SChapter(
            name = when {
                this@ChaptersListDto.name.contains("Розділ") -> "Том $vol ${this@ChaptersListDto.name}"
                else -> "Том $vol Розділ $chp ${this@ChaptersListDto.name}"
            },
            url = "$slug/$mangaSlug",
            dateUpload = Instant.tryParse(time),
            volume = volumeOrder.toInt(),
            number = number,
            scanlators = translationTeams?.map { it.name }.orEmpty(),
            stats = SChapter.Stats(views = viewsCount.toLong(), likes = likesCount.toLong()),
            memo = buildJsonObject {
                put("age", ageBracket)
            },
        )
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
    val translators: List<Pair<String, String>>? = emptyList(),
)
