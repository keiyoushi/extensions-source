package eu.kanade.tachiyomi.extension.all.tappytoon

import keiyoushi.lib.i18n.Intl
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlin.time.Instant

interface Accessible {
    val isAccessible: Boolean
}

inline val <A : Accessible> List<A>.accessible: List<A>
    get() = filter { it.isAccessible }

@Serializable
class Comic(
    private val id: Int,
    private val title: String,
    private val slug: String,
    private val longDescription: String,
    private val posterThumbnailUrl: String,
    private val images: Images,
    private val isHiatus: Boolean,
    override val isAccessible: Boolean,
    private val isCompleted: Boolean,
    private val isSuperHighQualitySupported: Boolean,
    val ageRating: AgeRating,
    private val contentRating: String,
    private val genres: List<Genre>,
    private val majorLabels: List<String>,
    private val authors: List<Name>,
    private val averageScore: Double,
    private val scoreUserCount: Int,
    private val totalViewCount: Long,
    private val notice: String?,
) : Accessible {
    fun toSManga(intl: Intl, coverSize: String): SManga {
        val authorNames = authors.joinToString().ifEmpty { null }
        return SManga(
            url = "$slug|$id",
            title = title,
            thumbnailUrl = images.poster?.let { "${it.url}?size=$coverSize" } ?: posterThumbnailUrl,
            banner = images.wide?.let { "${it.url}?size=large" },
            author = authorNames,
            artist = authorNames,
            description = MarkdownDescription.Builder()
                .description(intl["mature_login_note"].takeUnless { ageRating.canUserRead })
                .description(longDescription)
                .description(notice)
                .build(),
            genres = buildSet {
                genres.mapTo(this) { it.localizedName(intl) }
                addAll(majorLabels)
                add("Rating: $ageRating")
                if (isSuperHighQualitySupported) add("HD")
            }.toList(),
            status = when {
                isCompleted -> SManga.Status.COMPLETED
                isHiatus -> SManga.Status.ON_HIATUS
                else -> SManga.Status.ONGOING
            },
            contentRating = when (contentRating) {
                "pg" -> SManga.ContentRating.Everyone
                "sixteen_plus" -> SManga.ContentRating.Mature
                "steamy", "uncut" -> SManga.ContentRating.Adults
                else -> null
            },
            // Series without votes have a score of 10
            rating = if (scoreUserCount > 0) SManga.Rating.of(averageScore, 10, scoreUserCount) else null,
            stats = SManga.Stats(views = totalViewCount),
            readingMode = SManga.ReadingMode.LongStrip,
        )
    }
}

@Serializable
class Images(
    // The poster without its title logo: the one with it stops at 420x610
    @SerialName("cover/poster_wo_big") val poster: Image?,
    @SerialName("cover/wide_wo") val wide: Image?,
)

@Serializable
class Image(val url: String)

@Serializable
class Genre(private val alias: String, private val name: String) {
    // The API mixes languages in the names
    fun localizedName(intl: Intl) = when (alias) {
        "romance" -> intl["genre_romance"]
        "fantasy" -> intl["genre_fantasy"]
        "drama" -> "Drama"
        else -> name
    }
}

@Serializable
class AgeRating(
    private val name: String,
    val canUserRead: Boolean,
) {
    override fun toString() = name
}

@Serializable
class Name(private val name: String) {
    override fun toString() = name
}

@Serializable
class Chapter(
    private val id: Int,
    private val order: Double,
    private val title: String,
    private val subtitle: String,
    private val thumbnailUrl: String,
    override val isAccessible: Boolean,
    private val isFree: Boolean,
    private val isUserUnlocked: Boolean,
    private val isUserRented: Boolean,
    private val willAccessibleAt: String,
) : Accessible {
    val isLocked: Boolean
        get() = !isFree && !isUserUnlocked && !isUserRented

    fun toSChapter(canUserRead: Boolean) = SChapter(
        url = id.toString(),
        name = if (subtitle.isNotBlank()) "$title - ${subtitle.trim()}" else title,
        // The titles restart their numbers with each season
        number = order + 1,
        dateUpload = Instant.tryParse(willAccessibleAt),
        thumbnail = SChapter.Thumbnail(thumbnailUrl, aspectRatio = 1.5),
        contentAccess = when {
            !canUserRead || isLocked -> SChapter.ContentAccess.Locked
            isFree -> SChapter.ContentAccess.Open
            else -> SChapter.ContentAccess.Unlocked
        },
    )
}

@Serializable
class Media(private val media: List<PageImage>) : List<PageImage> by media

@Serializable
class PageImage(private val path: String) {
    override fun toString() = path
}

@Serializable
class ErrorResponse(val message: String)

@Serializable
class BookState(
    val axios: JsonElement,
    val entities: Entities,
)

@Serializable
class Entities(val comics: Map<String, ComicSlug> = emptyMap())

@Serializable
class ComicSlug(
    private val id: Int,
    val slug: String,
    val title: String,
) {
    override fun toString() = "$slug|$id"
}

@Serializable
class AxiosHeaders(
    @SerialName("Authorization") val authorization: String,
    @SerialName("X-Device-Uuid") val deviceUuid: String,
)
