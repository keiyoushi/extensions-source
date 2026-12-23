package eu.kanade.tachiyomi.extension.ar.procomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import kotlin.time.Instant

@Serializable
class ContentPageDto(
    val data: List<ContentDto>,
    val meta: MetaDto,
) {
    val hasNextPage get() = meta.page < meta.pages
}

@Serializable
class MetaDto(
    val page: Int,
    val pages: Int,
)

@Serializable
class ContentDto(
    private val id: Int,
    private val title: String,
    private val slug: String,
    private val type: String,
    private val description: String?,
    private val progress: String?,
    private val thumbnail: String?,
    private val coverImage: String?,
    @SerialName("cdn_path") private val cdnPath: String,
    @SerialName("favorites_count") private val favorites: Long?,
    private val metadata: MetadataDto?,
    private val isBlockedSeries: Boolean = false,
) {
    // Novels are text-only; blocked series need a login.
    val isReadable get() = type != "novel" && !isBlockedSeries

    // The site filters genres on the page of results it gets back, by English name.
    fun hasGenres(included: List<String>, excluded: List<String>): Boolean {
        val genres = metadata?.genres.orEmpty()
        return genres.containsAll(included) && genres.none { it in excluded }
    }

    private fun toSManga(siteHost: String) = SManga(
        url = id.toString(),
        title = title,
        thumbnailUrl = (coverImage ?: metadata?.coverImage ?: thumbnail).toImageUrl(siteHost),
        memo = buildJsonObject {
            put("slug", slug)
            put("type", type)
        },
    )

    private fun String?.toImageUrl(siteHost: String) = if (this?.startsWith("/") == true) {
        HttpUrl.Builder().scheme("https").host("$cdnPath.$siteHost").encodedPath(this).build().toString()
    } else {
        this
    }

    fun toDetails(siteHost: String) = toSManga(siteHost).apply {
        altTitles = listOfNotNull(metadata?.originalTitle) + metadata?.altTitles.orEmpty()
        banner = metadata?.coverBackdrop.toImageUrl(siteHost)
        author = metadata?.author
        artist = metadata?.artist
        originalLanguage = when (metadata?.origin ?: type) {
            "japanese", "manga" -> "ja"
            "korean", "manhwa" -> "ko"
            "chinese", "manhua" -> "zh"
            "english" -> "en"
            else -> null
        }
        stats = SManga.Stats(followers = favorites)
        description = MarkdownDescription.Builder()
            .description(metadata?.descriptions?.arabic?.ifBlank { null } ?: this@ContentDto.description)
            .build()
        genres = buildList {
            add(type.replaceFirstChar(Char::titlecase))
            metadata?.let { meta ->
                meta.origin?.let { add(it.replaceFirstChar(Char::titlecase)) }
                meta.year?.let { add(it) }
                meta.genres?.let { addAll(it) }
                meta.tags?.let { addAll(it) }
            }
        }
        status = when (progress?.trim()) {
            "مستمر" -> SManga.Status.ONGOING
            "مكتمل" -> SManga.Status.COMPLETED
            "متوقف", "متوقف من الراو" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        initialized = true
    }
}

@Serializable
class MetadataDto(
    @Serializable(with = StringOrListSerializer::class) val author: String?,
    @Serializable(with = StringOrListSerializer::class) val artist: String?,
    val origin: String?,
    val year: String?,
    val genres: List<String>?,
    val tags: List<String>?,
    val altTitles: List<String>?,
    val originalTitle: String?,
    val descriptions: DescriptionsDto?,
    val coverImage: String?,
    val coverBackdrop: String?,
)

@Serializable
class DescriptionsDto(
    @SerialName("ar") val arabic: String?,
)

@Serializable
class GenreDto(
    val en: String,
    @SerialName("ar") val arabic: String?,
)

@Serializable
class ChapterPageDto(
    val data: List<ChapterDto>,
    val total: Int,
)

@Serializable
class ChapterDto(
    private val id: Int,
    @SerialName("chapter_number") private val number: String,
    private val title: String?,
    private val language: String,
    private val translator: String?,
    @SerialName("published_at") private val publishedAt: String?,
    private val lockedForever: Boolean = false,
    private val lockedByCoins: Boolean = false,
    private val lockedByShortlink: Boolean = false,
    private val lockedByExclusive: Boolean = false,
    private val views: Long?,
    private val metadata: ChapterMetadataDto?,
) {
    val isArabic get() = language == "AR"
    val isLocked get() = lockedForever || lockedByCoins || lockedByShortlink || lockedByExclusive

    fun toSChapter(seriesSlug: String) = SChapter(
        url = id.toString(),
        name = buildString {
            append("\u200Fالفصل ", number)
            title?.takeIf { it.isNotBlank() && it != number }?.let { append(" \u200F- ", it) }
        },
        number = number.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(translator),
        dateUpload = Instant.tryParse(publishedAt),
        thumbnail = metadata?.chapterImageUrl?.ifBlank { null }?.let { SChapter.Thumbnail(it) },
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        stats = SChapter.Stats(views = views),
        memo = buildJsonObject {
            put("slug", seriesSlug)
            put("number", number)
        },
    )
}

@Serializable
class ChapterMetadataDto(
    val chapterImageUrl: String?,
)

@Serializable
class ChapterRefDto(
    @SerialName("content_id") val contentId: Int,
)

// One page slot of the reader, see slot.js.
@Serializable
class SlotDto(
    // The failed page, by its performance.timeOrigin.
    val error: Double?,
    val touch: Boolean = false,
    // The slot is still being scrolled to.
    val moving: Boolean = false,
    // The reader waits on its security check.
    val check: Boolean = false,
    val count: Int?,
    val origin: String?,
    val url: String?,
    val pieces: List<PieceDto>?,
)

@Serializable
class PageRefDto(
    val chapter: String,
    val index: Int,
)

// Position and size in fractions of the page.
@Serializable
class PieceDto(
    val url: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

object StringOrListSerializer : JsonTransformingSerializer<String>(String.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement = when (element) {
        is JsonArray -> JsonPrimitive(element.joinToString { (it as? JsonPrimitive)?.content ?: "" })
        else -> element
    }
}
