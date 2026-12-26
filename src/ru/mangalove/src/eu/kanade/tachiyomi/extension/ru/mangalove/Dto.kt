package eu.kanade.tachiyomi.extension.ru.mangalove

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class CatalogDto(
    val manga: List<MangaDto>,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
class RelatedDto(val similar: List<MangaDto>)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    @SerialName("cover_url") private val coverUrl: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id,
        title = title,
        thumbnailUrl = coverUrl?.let { baseUrl.toHttpUrl().resolve(it).toString() },
    )
}

@Serializable
class DetailsDto(
    private val id: String,
    private val title: String,
    @SerialName("title_en") private val englishTitle: String?,
    @SerialName("cover_url") private val coverUrl: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val genres: List<String>,
    private val themes: List<String> = emptyList(),
    private val status: String,
    private val team: TranslationDto?,
    @SerialName("original_language") private val originalLanguage: String?,
    @SerialName("age_rating") private val ageRating: String?,
    @SerialName("rating_avg") private val rating: Double?,
    @SerialName("rating_count") private val votes: Int?,
    @SerialName("bookmarks_count") private val bookmarks: Long?,
    private val year: Int?,
) {
    fun toSManga(baseUrl: String, tags: List<TagDto>) = SManga(
        url = id,
        title = title,
        altTitles = listOfNotNull(englishTitle),
        thumbnailUrl = coverUrl?.let { baseUrl.toHttpUrl().resolve(it).toString() },
        author = author?.ifEmpty { null },
        artist = artist?.ifEmpty { null },
        description = MarkdownDescription.Builder().description(description).build(),
        genres = (listOfNotNull(TYPES[originalLanguage]) + (genres + themes).map { RUSSIAN_GENRES[it] ?: it } + tags.map { it.name }).distinct(),
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> if (team?.status == "ongoing") SManga.Status.PUBLISHING_FINISHED else SManga.Status.COMPLETED
            "hiatus", "paused" -> SManga.Status.ON_HIATUS
            "dropped" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = originalLanguage,
        contentRating = when (ageRating) {
            "all", "0", "6" -> SManga.ContentRating.Everyone
            "12" -> SManga.ContentRating.Teen
            "16" -> SManga.ContentRating.Mature
            "18" -> SManga.ContentRating.Adults
            else -> null
        },
        rating = SManga.Rating.of(rating, max = 10, votes = votes),
        stats = SManga.Stats(followers = bookmarks),
        extraInfo = listOf(SManga.ExtraInfo("Год выпуска", year?.toString())),
        readingMode = if ("Long Strip" in themes) SManga.ReadingMode.LongStrip else null,
    )
}

@Serializable
class TranslationDto(@SerialName("translation_status") val status: String?)

@Serializable
class TagsDto(val tags: List<TagDto>)

@Serializable
class TagDto(
    val id: Int,
    @SerialName("name_ru") val name: String,
    val titles: Int?,
)

@Serializable
class TeamsDto(val teams: List<TeamDto>)

@Serializable
class TeamDto(
    val slug: String,
    val name: String,
    val titles: Int,
)

@Serializable
class FilterData(val tags: List<TagDto>, val teams: List<TeamDto>)

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
    val total: Int,
    @SerialName("actual_lang") val language: String?,
    val branches: List<BranchDto> = emptyList(),
)

@Serializable
class BranchDto(
    val id: Int,
    @SerialName("is_alt") val isAlt: Boolean,
    val chapters: Int,
)

@Serializable
class ChapterDto(
    private val id: String,
    @SerialName("chapter_num") private val numberText: String,
    private val volume: Int?,
    private val title: String,
    @SerialName("scanlation_group") private val team: String?,
    @SerialName("published_at") private val publishedAt: String,
) {
    val number get() = numberText.toDouble()

    fun toSChapter(mangaId: String) = SChapter(
        url = id,
        name = buildString {
            volume?.let { append("Том ", it, " ") }
            append("Глава ", numberText)
            if (title !in listOf("Глава $numberText", "Chapter $numberText", "Chapter None", numberText)) append(" - ", title)
        },
        volume = volume,
        number = number,
        scanlators = listOfNotNull(team),
        dateUpload = Instant.tryParse(publishedAt),
        memo = buildJsonObject { put(MANGA_ID, mangaId) },
    )
}

@Serializable
class PagesDto(val pages: List<String>)
