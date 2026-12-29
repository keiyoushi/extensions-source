package eu.kanade.tachiyomi.extension.zh.tongli

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

@Serializable
class PopularResponseDto(@SerialName("RankingSet") val rankingSet: List<RankingSetDto>)

@Serializable
class RankingSetDto(@SerialName("Week") val week: List<MangaDto>)

@Serializable
class MangaDto(
    @JsonNames("BookTitle", "Title") private val bookTitle: String,
    @JsonNames("BookCoverURL", "CoverURL") private val bookCoverURL: String?,
    @SerialName("BookGroupID") private val bookGroupID: String,
    @SerialName("IsSerial") private val isSerial: Boolean,
) {
    fun toSManga() = SManga(
        url = "$bookGroupID,$isSerial",
        title = bookTitle,
        thumbnailUrl = bookCoverURL,
    )
}

@Serializable
class LatestResponseDto(
    @SerialName("TotalPage") val totalPage: Int,
    @SerialName("Page") val page: Int,
    @SerialName("Books") val books: List<MangaDto>,
)

@Serializable
class ChapterDto(
    @SerialName("BookID") private val bookID: String,
    @SerialName("Vol") private val vol: String,
    @SerialName("IsUpcoming") val isUpcoming: Boolean,
    @SerialName("IsPurchased") private val isPurchased: Boolean,
    @SerialName("IsFree") private val isFree: Boolean,
) {
    fun toSChapter() = SChapter(
        url = bookID,
        name = vol,
        contentAccess = when {
            isFree -> SChapter.ContentAccess.Open
            isPurchased -> SChapter.ContentAccess.Unlocked
            else -> SChapter.ContentAccess.Locked
        },
    )
}

@Serializable
class DetailsDto(
    @SerialName("Title") private val title: String,
    @SerialName("CoverURL") private val coverURL: String?,
    @SerialName("Authors") private val authors: List<AuthorDto>,
    @SerialName("Introduction") private val introduction: String?,
    @SerialName("BookGroupID") private val bookGroupID: String,
    @SerialName("IsSerial") private val isSerial: Boolean,
    @SerialName("Grade18") private val grade18: Boolean,
    @SerialName("Rank") private val rank: RankDto,
    @SerialName("IsPortrait") private val isPortrait: Boolean,
    @SerialName("IsLTR") private val isLTR: Boolean,
) {
    fun toSManga() = SManga(
        url = "$bookGroupID,$isSerial",
        title = title,
        thumbnailUrl = coverURL,
        artist = authors.filter { it.isArtist() }.joinToString { it.name }.ifEmpty { null },
        author = authors.filterNot { it.isArtist() }.joinToString { it.name }.ifEmpty { null },
        contentRating = if (grade18) SManga.ContentRating.Adults else null,
        rating = rank.toRating(),
        description = MarkdownDescription.Builder().description(introduction).build(),
        readingMode = when {
            isPortrait -> SManga.ReadingMode.LongStrip
            isLTR -> SManga.ReadingMode.LeftToRight
            else -> SManga.ReadingMode.RightToLeft
        },
        initialized = true,
    )

    // Next to the author of the original story, the artist goes without a title
    private fun AuthorDto.isArtist() = when (title) {
        "漫畫", "作畫", "繪" -> true
        null, "" -> authors.any { it.title == "原作" || it.title == "原案" }
        else -> false
    }
}

@Serializable
class RankDto(
    @SerialName("RankStar") private val rankStar: Double,
    @SerialName("RankCount") private val rankCount: Int,
) {
    fun toRating() = if (rankCount > 0) SManga.Rating.of(rankStar, 5, rankCount) else null
}

@Serializable
class AuthorDto(@SerialName("Name") val name: String, @SerialName("Title") val title: String?)

@Serializable
class PageListResponseDto(@SerialName("Pages") val pages: List<ImageDto>)

@Serializable
class ErrorDto(@SerialName("Error") val error: String)

@Serializable
class ImageDto(@SerialName("ImageURL") val imageURL: String)

@Serializable
class TokenResponseDto(
    @JsonNames("id_token") val idToken: String,
    @JsonNames("refresh_token") val refreshToken: String,
)
