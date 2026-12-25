package eu.kanade.tachiyomi.extension.all.pratilipicomics

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class AccessTokenDto(
    val accessToken: String,
)

@Serializable
class ComicListResponseDto(
    val pratilipi: ComicListBodyDto?,
)

@Serializable
class ComicListBodyDto(
    val data: List<ComicCardWrapperDto> = emptyList(),
    val nextSegment: String?,
)

@Serializable
class ComicCardWrapperDto(
    private val attributes: ComicCardAttributesDto?,
) {
    fun toSManga(): SManga? {
        val attr = attributes ?: return null
        val id = attr.seriesId ?: return null
        val titleText = attr.title ?: attr.displayTitle ?: return null
        return SManga(
            url = id.toString(),
            title = titleText,
            thumbnailUrl = attr.coverImageUrl,
        )
    }
}

@Serializable
class ComicCardAttributesDto(
    val seriesId: Long?,
    val title: String?,
    val displayTitle: String?,
    val coverImageUrl: String?,
)

@Serializable
class SearchResponseDto(
    val hits: SearchHitsDto?,
)

@Serializable
class SearchHitsDto(
    val data: List<ComicCardWrapperDto> = emptyList(),
    @SerialName("next_segment") val nextSegment: String?,
)

@Serializable
class SeriesResponseDto(
    val data: SeriesDetailDto,
)

@Serializable
class SeriesDetailDto(
    private val seriesId: Long,
    private val title: String,
    private val titleEn: String?,
    private val summary: String?,
    private val coverImageUrl: String?,
    private val state: String?,
    private val author: AuthorDto?,
    private val category: CategoryContainerDto?,
    private val comicSocial: ComicSocialDto?,
    private val subscription: SubscriptionDto?,
) {
    fun toSManga(): SManga = SManga(
        url = seriesId.toString(),
        title = title,
        thumbnailUrl = coverImageUrl,
        description = MarkdownDescription.Builder().description(summary).build(),
        author = author?.fullName ?: author?.displayName ?: author?.name,
        genres = category?.system.orEmpty().mapNotNull { it.attributes?.name?.trim()?.takeIf(String::isNotEmpty) },
        status = when (state?.lowercase()) {
            "inprogress", "ongoing" -> SManga.Status.ONGOING
            "completed", "finished" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        altTitles = listOfNotNull(titleEn?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }),
        rating = comicSocial?.let { social ->
            SManga.Rating.of(social.averageRating, max = 5, votes = social.reviewCount)
        },
        stats = SManga.Stats(followers = subscription?.subscribers),
    )
}

@Serializable
class AuthorDto(
    val fullName: String?,
    val displayName: String?,
    val name: String?,
)

@Serializable
class CategoryContainerDto(
    val system: List<CategoryEntryDto> = emptyList(),
)

@Serializable
class CategoryEntryDto(
    val attributes: CategoryAttributesDto?,
)

@Serializable
class CategoryAttributesDto(
    val name: String?,
)

@Serializable
class ComicSocialDto(
    val averageRating: Double?,
    val reviewCount: Int?,
)

@Serializable
class SubscriptionDto(
    val subscribers: Long?,
)

@Serializable
class EpisodeListResponseDto(
    val data: List<EpisodeWrapperDto> = emptyList(),
    val nextSegment: String?,
)

@Serializable
class EpisodeWrapperDto(
    private val attributes: EpisodeAttributesDto?,
) {
    fun toSChapter(): SChapter? {
        val attr = attributes ?: return null
        val id = attr.pratilipiId ?: return null
        val published = attr.publishedAt ?: return null
        val nameText = attr.title ?: attr.displayTitle ?: return null
        val locked = (attr.part ?: Int.MAX_VALUE) > 3 ||
            (attr.dailyPassLock == true && attr.dailyPassAccessible != true)
        return SChapter(
            url = id.toString(),
            name = nameText,
            number = attr.part?.toDouble() ?: Double.NaN,
            dateUpload = published,
            contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }

    val partNumber: Int
        get() = attributes?.part ?: 0
}

@Serializable
class EpisodeAttributesDto(
    val pratilipiId: Long?,
    val title: String?,
    val displayTitle: String?,
    val part: Int?,
    val publishedAt: Long?,
    val dailyPassLock: Boolean?,
    val dailyPassAccessible: Boolean?,
)

@Serializable
class EpisodeWebResponseDto(
    val data: EpisodeWebDataDto,
)

@Serializable
class EpisodeWebDataDto(
    val pratilipiId: Long,
    val content: EpisodeContentWrapperDto?,
)

@Serializable
class EpisodeContentWrapperDto(
    val imageBaseUrl: String?,
    val content: EpisodeContentBodyDto?,
)

@Serializable
class EpisodeContentBodyDto(
    val chapters: List<EpisodeChapterDto> = emptyList(),
)

@Serializable
class EpisodeChapterDto(
    val pages: List<EpisodePageDto> = emptyList(),
)

@Serializable
class EpisodePageDto(
    val pagelets: List<EpisodePageletDto> = emptyList(),
)

@Serializable
class EpisodePageletDto(
    val type: String?,
    val data: EpisodePageletDataDto?,
)

@Serializable
class EpisodePageletDataDto(
    val name: String?,
)
