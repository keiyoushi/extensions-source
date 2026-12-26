package eu.kanade.tachiyomi.extension.be.anibel

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock

const val MANGA_SLUG = "mangaSlug"

@Serializable
class LatestVariables(
    private val offset: Int,
)

@Serializable
class SearchVariables(
    private val offset: Int,
    private val filters: MediaFilters,
)

@Serializable
class MediaFilters(
    private val query: String?,
    private val status: String?,
    private val type: List<String>?,
    private val year: List<Int>?,
    private val genres: List<String>?,
    private val translators: List<String>?,
    private val editors: List<String>?,
    private val cleanners: List<String>?,
    private val typpers: List<String>?,
)

@Serializable
class DetailsVariables(
    private val slug: String,
)

@Serializable
class PagesVariables(
    private val slug: String,
    private val chapter: Double,
)

@Serializable
class ResultDto<T>(
    val result: T,
)

@Serializable
class MangaListDto(
    private val totalDocs: Int,
    private val docs: List<MangaDto>,
) {
    fun toMangasPage(page: Int) = MangasPage(docs.map { it.toSManga() }, page * PAGE_SIZE < totalDocs)
}

@Serializable
class MangaDto(
    private val slug: String,
    private val title: TitleDto,
    private val poster: String,
) {
    fun toSManga() = SManga(url = slug, title = title.be, thumbnailUrl = poster)
}

@Serializable
class TitleDto(
    val be: String,
    // Only on the series page
    private val ru: String?,
    private val en: String?,
    private val alt: List<String>?,
) {
    val alternatives get() = listOfNotNull(ru, en) + alt.orEmpty()
}

@Serializable
class DescriptionDto(
    val be: String,
)

@Serializable
class CountDto(
    val total: Long,
)

@Serializable
class MangaDetailsDto(
    private val slug: String,
    private val title: TitleDto,
    private val description: DescriptionDto,
    private val poster: String,
    private val wallpaper: String?,
    private val status: String,
    private val contentType: String,
    private val year: Int,
    private val genres: List<String>,
    private val isBelarusianAuthor: Boolean?,
    private val rating: Double,
    private val ratingStats: CountDto,
    private val markStats: CountDto,
    private val translators: List<String>,
    private val editors: List<String>,
    private val cleanners: List<String>,
    private val typpers: List<String>,
    private val chapters: List<ChapterDto>,
) {
    // The type of some series has a typo, which the site corrects too
    private val type get() = if (contentType == "manhva") "manhwa" else contentType

    fun toSManga() = SManga(
        url = slug,
        title = title.be,
        altTitles = title.alternatives,
        thumbnailUrl = poster,
        banner = wallpaper.takeIf { it != poster },
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "finished" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = if (isBelarusianAuthor == true) "be" else comicTypeLanguage(type),
        rating = SManga.Rating.of(rating.takeIf { it > 0 }, max = 10, votes = ratingStats.total),
        description = MarkdownDescription.Builder().description(description.be).build(),
        genres = listOfNotNull(TYPES[type]) + genres.map { GENRES[it] ?: it },
        extraInfo = listOf(
            SManga.ExtraInfo("Год", year.toString()),
            SManga.ExtraInfo("Перакладчыкі", translators),
            SManga.ExtraInfo("Рэдактары", editors),
            SManga.ExtraInfo("Клінеры", cleanners),
            SManga.ExtraInfo("Тайперы", typpers),
        ),
        stats = SManga.Stats(followers = markStats.total),
    )

    fun toSChapterList() = chapters.sortedByDescending { it.chapter }.map { it.toSChapter(slug) }
}

@Serializable
class ChapterDto(
    val chapter: Double,
    private val endChapter: Double?,
    private val title: String?,
    private val released: Long,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val number = chapter.toString().removeSuffix(".0")
        val label = if (endChapter != null && endChapter > chapter) {
            "$number-${endChapter.toString().removeSuffix(".0")} главы"
        } else {
            "$number глава"
        }
        return SChapter(
            url = number,
            name = if (title.isNullOrBlank() || title == number) label else "$label: $title",
            number = chapter,
            // The API gives an undated chapter the time of the request
            dateUpload = if (Clock.System.now().toEpochMilliseconds() - released > 60_000) released else 0,
            memo = buildJsonObject { put(MANGA_SLUG, mangaSlug) },
        )
    }
}

@Serializable
class PagesDto(
    private val images: List<ImageDto>,
) {
    fun toPageList() = images.mapIndexed { i, image -> Page(i, imageUrl = image.large) }
}

@Serializable
class ImageDto(
    val large: String,
)

@Serializable
class FilterOptionsDto(
    private val genres: List<String>,
    private val years: List<Int>,
    private val translators: List<String>,
    private val editors: List<String>,
    private val cleanners: List<String>,
    private val typpers: List<String>,
) {
    fun toFilters() = listOf(
        YearFilter(years),
        GenreFilter(genres),
        TranslatorFilter(translators),
        EditorFilter(editors),
        CleanerFilter(cleanners),
        TypesetterFilter(typpers),
    )
}
