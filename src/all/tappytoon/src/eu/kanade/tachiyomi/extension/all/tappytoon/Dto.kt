package eu.kanade.tachiyomi.extension.all.tappytoon

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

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
    private val genres: List<Name>,
    private val authors: List<Name>,
) : Accessible {
    fun toSManga(matureLoginMessage: String, coverSize: String) = SManga(url = "$slug|$id", title = title).apply {
        description = MarkdownDescription.Builder()
            .description(matureLoginMessage.takeUnless { ageRating.canUserRead })
            .description(longDescription)
            .build()
        thumbnailUrl = images.poster?.let { "${it.url}?size=$coverSize" } ?: posterThumbnailUrl
        author = authors.joinToString().ifEmpty { null }
        artist = author
        genres = buildList {
            this@Comic.genres.mapTo(this, Name::toString)
            add("Rating: $ageRating")
            if (isSuperHighQualitySupported) add("HD")
        }
        status = when {
            isCompleted -> SManga.Status.COMPLETED
            isHiatus -> SManga.Status.ON_HIATUS
            else -> SManga.Status.ONGOING
        }
    }
}

@Serializable
class Images(
    // The poster without its title logo: the one with it stops at 420x610
    @SerialName("cover/poster_wo_big") val poster: Poster?,
)

@Serializable
class Poster(val url: String)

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
    val id: Int,
    val order: Double,
    private val title: String,
    private val subtitle: String,
    override val isAccessible: Boolean,
    private val isFree: Boolean,
    private val isUserUnlocked: Boolean,
    private val isUserRented: Boolean,
    val willAccessibleAt: String,
) : Accessible {
    override fun toString() = buildString {
        append(title)
        if (subtitle.isNotBlank()) {
            append(" - ")
            append(subtitle.trim())
        }
    }

    val isLocked: Boolean
        get() = !isFree && !isUserUnlocked && !isUserRented
}

@Serializable
class Media(private val media: List<Image>) : List<Image> by media

@Serializable
class Image(private val path: String) {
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
