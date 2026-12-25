package eu.kanade.tachiyomi.extension.en.crunchyrollmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class Token(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
)

@Serializable
class TokenPayload(
    private val benefits: List<String>?,
) {
    val hasMangaAccess: Boolean
        get() {
            val benefits = benefits.orEmpty()
            return "cr_premium_plus" in benefits || ("cr_manga" in benefits && ("cr_fan_pack" in benefits || "cr_premium" in benefits))
        }
}

@Serializable
class ApiResponse<T>(
    val status: String,
    val result: T,
)

@Serializable
class TitleListResult(
    @SerialName("title_list_info") val titleListInfo: TitleListInfo,
)

@Serializable
class TitleListInfo(
    @SerialName("title_list") val titleList: List<Title>,
)

@Serializable
class Title(
    @SerialName("title_id") private val titleId: String,
    @SerialName("title_nm") private val titleName: String,
    @SerialName("thumbnail_url") private val thumbnailUrl: String?,
) {
    fun toSManga() = SManga(
        url = titleId,
        title = titleName,
        thumbnailUrl = thumbnailUrl,
    )
}

@Serializable
class TitleDetailResult(
    @SerialName("title_info") val titleInfo: TitleInfo,
)

@Serializable
class TitleInfo(
    @SerialName("title_id") private val titleId: String,
    @SerialName("title_nm") private val titleName: String,
    @SerialName("cp_nm") private val publisher: String?,
    @SerialName("author_list") private val authorList: List<Author>?,
    @SerialName("genre_list") private val genreList: List<Genre>?,
    @SerialName("title_introduction") private val introduction: String?,
    @SerialName("next_release_schedule") private val nextReleaseSchedule: String?,
    @SerialName("rating_type") private val ratingType: String?,
    @SerialName("is_completed") private val isCompleted: Boolean?,
    @SerialName("thumbnail_url") private val thumbnailUrl: String?,
    @SerialName("title_banner_url") private val bannerUrl: String?,
    @SerialName("contents_list") private val contentsList: List<Content>,
) {
    fun toSManga() = SManga(
        url = titleId,
        title = titleName,
        thumbnailUrl = thumbnailUrl,
        banner = bannerUrl,
        author = authorList?.joinToString { it.name },
        genres = genreList?.map { it.name }.orEmpty(),
        status = when (isCompleted) {
            true -> SManga.Status.COMPLETED
            false -> SManga.Status.ONGOING
            null -> SManga.Status.UNKNOWN
        },
        contentRating = when (ratingType) {
            "ALL", "PG" -> SManga.ContentRating.Everyone
            "12+", "14+" -> SManga.ContentRating.Teen
            "16+" -> SManga.ContentRating.Mature
            "18+" -> SManga.ContentRating.Adults
            else -> null
        },
        description = MarkdownDescription.Builder()
            .description(introduction)
            .build(),
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", publisher),
            SManga.ExtraInfo("Next release", nextReleaseSchedule),
        ),
    )

    fun toSChapters(locked: Boolean) = contentsList.map { it.toSChapter(titleId, locked) }
}

@Serializable
class Author(
    @SerialName("author_nm") val name: String,
)

@Serializable
class Genre(
    @SerialName("genre_nm") val name: String,
)

@Serializable
class Content(
    @SerialName("content_id") private val contentId: String,
    @SerialName("content_nm") private val contentName: String,
    @SerialName("chapter_no") private val chapterNo: String?,
    @SerialName("open_dt") private val openDate: String?,
) {
    fun toSChapter(titleId: String, locked: Boolean) = SChapter(
        url = contentId,
        name = if (locked) "🔒 $contentName" else contentName,
        number = chapterNo?.toDoubleOrNull() ?: Double.NaN,
        dateUpload = dateFormat.tryParseDate(openDate),
        memo = buildJsonObject {
            put("title_id", titleId)
        },
    )
}

private val dateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC)

@Serializable
class PrepareReadingResult(
    @SerialName("reading_content_info") val info: ReadingContentInfo,
)

@Serializable
class ReadingContentInfo(
    @SerialName("content_url") val contentUrl: String,
    val s: String,
    val d: String,
)

@Serializable
class ViewerMeta(
    val pages: List<ViewerPage>,
)

@Serializable
class ViewerPage(
    val src: String,
    val key: String,
)

@Serializable
class SettingListInfo(
    val filterList: FilterOptions,
)

@Serializable
class FilterOptions(
    val genre: List<GenreOption>,
)

@Serializable
class GenreOption(
    val label: String,
    val value: String,
)
