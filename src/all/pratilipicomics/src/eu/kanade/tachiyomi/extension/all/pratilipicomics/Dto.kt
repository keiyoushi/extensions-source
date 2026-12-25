package eu.kanade.tachiyomi.extension.all.pratilipicomics

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class AccessTokenDto(
    val accessToken: String,
)

@Serializable
class LoginResponseDto(
    val accessToken: String?,
    val message: String?,
    val email: String?,
    val password: String?,
)

internal fun extractLoginErrorMessage(body: LoginResponseDto?, httpCode: Int): String = body?.email?.takeIf(String::isNotBlank)
    ?: body?.password?.takeIf(String::isNotBlank)
    ?: body?.message?.takeIf(String::isNotBlank)
    ?: "Pratilipi login failed (HTTP $httpCode)."

internal fun resolveAuthenticatedToken(body: LoginResponseDto?, headerToken: String?, boundGuestToken: String): String = body?.accessToken?.takeIf(String::isNotBlank)
    ?: headerToken?.takeIf(String::isNotBlank)
    ?: boundGuestToken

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

internal const val WEB_FREE_EPISODE_COUNT = 3
internal const val DEFAULT_IMAGE_BASE_URL = "https://static-assets.pratilipicomics.com/pratilipi/content/image"

internal enum class EpisodeAccessRestriction {
    APP_ONLY,
    DAILY_PASS,
    PREMIUM,
}

internal fun mapPublishedEpisodesToChapters(
    episodes: List<EpisodeWrapperDto>,
    hasUserSession: Boolean = false,
): List<SChapter> {
    val published = episodes
        .mapNotNull { wrapper ->
            val attr = wrapper.attributes ?: return@mapNotNull null
            val id = attr.pratilipiId ?: return@mapNotNull null
            val publishedAt = attr.publishedAt ?: return@mapNotNull null
            val name = attr.title ?: attr.displayTitle ?: return@mapNotNull null
            Triple(id, publishedAt, name to attr)
        }
        .sortedWith(compareBy({ it.third.second.part ?: Int.MAX_VALUE }, { it.first }))

    return published
        .mapIndexed { publishedIndex, (id, publishedAt, nameAndAttr) ->
            val (nameText, attr) = nameAndAttr
            val restrictions = attr.restrictionsFor(publishedIndex, hasUserSession)
            SChapter(
                url = id.toString(),
                name = nameText,
                number = attr.part?.toDouble() ?: Double.NaN,
                dateUpload = publishedAt,
                contentAccess = if (restrictions.isNotEmpty()) {
                    SChapter.ContentAccess.Locked
                } else {
                    SChapter.ContentAccess.Open
                },
            )
        }
        .asReversed()
}

internal fun extractImageUrls(
    data: EpisodeWebDataDto,
    defaultImageBaseUrl: String = DEFAULT_IMAGE_BASE_URL,
): List<String> {
    val contentWrapper = data.content ?: return emptyList()
    val imageBaseUrl = contentWrapper.imageBaseUrl?.takeIf(String::isNotBlank) ?: defaultImageBaseUrl
    val baseHttpUrl = imageBaseUrl.toHttpUrl()
    return contentWrapper.content?.chapters.orEmpty()
        .flatMap { it.pages }
        .flatMap { it.pagelets }
        .filter { it.type == "IMAGE" }
        .mapNotNull { it.data?.name?.takeIf(String::isNotBlank) }
        .map { name ->
            baseHttpUrl.newBuilder()
                .addQueryParameter("pratilipiId", data.pratilipiId.toString())
                .addQueryParameter("name", name)
                .build()
                .toString()
        }
}

@Serializable
class EpisodeListResponseDto(
    val data: List<EpisodeWrapperDto> = emptyList(),
    val nextSegment: String?,
)

@Serializable
class EpisodeWrapperDto(
    val attributes: EpisodeAttributesDto?,
) {
    fun toSChapter(publishedIndex: Int): SChapter? {
        val attr = attributes ?: return null
        val id = attr.pratilipiId ?: return null
        val published = attr.publishedAt ?: return null
        val nameText = attr.title ?: attr.displayTitle ?: return null
        val restrictions = attr.restrictionsFor(publishedIndex)
        return SChapter(
            url = id.toString(),
            name = nameText,
            number = attr.part?.toDouble() ?: Double.NaN,
            dateUpload = published,
            contentAccess = if (restrictions.isNotEmpty()) {
                SChapter.ContentAccess.Locked
            } else {
                SChapter.ContentAccess.Open
            },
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
    val gullak: EpisodeGullakDto?,
    val release: EpisodeReleaseDto?,
) {
    internal fun isDailyPassLocked(): Boolean = dailyPassLock == true && dailyPassAccessible != true

    internal fun isPremiumRestricted(): Boolean = (release?.premierCost ?: 0) > 0 || gullak?.canAccess == false

    internal fun isAppOnlyOnWeb(publishedIndex: Int): Boolean = publishedIndex >= WEB_FREE_EPISODE_COUNT

    internal fun restrictionsFor(
        publishedIndex: Int,
        hasUserSession: Boolean = false,
    ): Set<EpisodeAccessRestriction> = buildSet {
        if (isDailyPassLocked()) add(EpisodeAccessRestriction.DAILY_PASS)
        if (isPremiumRestricted()) add(EpisodeAccessRestriction.PREMIUM)
        if (!hasUserSession && isAppOnlyOnWeb(publishedIndex)) add(EpisodeAccessRestriction.APP_ONLY)
    }
}

@Serializable
class EpisodeGullakDto(
    val canAccess: Boolean?,
)

@Serializable
class EpisodeReleaseDto(
    val state: String?,
    val premierCost: Int?,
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
    val width: Int?,
    val height: Int?,
    val ratio: Int?,
)
