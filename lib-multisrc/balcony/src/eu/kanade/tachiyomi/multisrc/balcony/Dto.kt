package eu.kanade.tachiyomi.multisrc.balcony

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64

const val MEMO_ID = "id"

@Serializable
class DetailPageDto(val ssrDetail: SeriesPageContentDto?)

@Serializable
class ViewerPageDto(
    val episodeData: EpisodeDataDto,
)

@Serializable
class EpisodeDataDto(
    val result: EpisodeDto?,
    val error: ErrorDto?,
)

@Serializable
class ErrorDto(val code: String)

@Serializable
class EpisodeDto(
    val isScramble: Boolean,
    val isEncryptedImage: Boolean,
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val imagePath: String,
    val height: Int,
    val line: String?,
    private val point: String?,
) {
    fun getOrder(key: ByteArray): List<Int> = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(point!!)
        .aesDecrypt(aesCbc(key, iv = key.copyOf(16)))
        .decodeToString()
        .parseAs()
}

@Serializable
class KeyBodyDto(private val line: String?)

@Serializable
class ApiResultDto<T>(val data: T)

@Serializable
class ListItemDto(
    private val id: Long,
    val alias: String,
    private val title: String,
    private val creators: String?,
    private val thumbnails: List<ThumbnailDto>,
    private val type: String?,
) {
    val isNovel get() = type == NOVEL

    fun toSManga() = SManga(
        url = alias,
        title = title.trim(),
        thumbnailUrl = thumbnails.cover(),
        author = creators,
        memo = buildJsonObject { put(MEMO_ID, id) },
    )
}

@Serializable
class ThumbnailDto(
    val imagePath: String,
    val type: String,
)

private fun List<ThumbnailDto>.find(type: String) = firstOrNull { it.type == type }?.imagePath

// Related titles only carry the portrait card
private fun List<ThumbnailDto>.cover(type: String = "MAIN") = find(type) ?: find("VERTICAL")

@Serializable
class ContentDto(
    val id: Long,
    private val alias: String,
    private val title: String,
    private val type: String,
    private val isEpub: Boolean,
    private val isAdult: Boolean,
    private val creators: List<CreatorDto>,
    private val tags: List<TagDto>,
    private val synopsis: String?,
    private val status: String,
    private val viewCount: Long,
    private val favoriteCount: Long,
    private val thumbnails: List<ThumbnailDto>,
    private val episodes: List<ContentEpisodeDto>,
) {
    val isNovel get() = type == NOVEL

    fun toSManga(coverType: String, scheduleLabel: String): SManga {
        val (artists, authors) = creators.partition { it.type == "ARTIST" }
        val (days, genres) = tags.filter { it.type != "FREETIME" }.partition { "SCHEDULE" in it.type }
        return SManga(
            url = alias,
            title = title.trim(),
            thumbnailUrl = thumbnails.cover(coverType),
            banner = thumbnails.find("DETAIL"),
            author = authors.joinToString { it.name }.ifEmpty { null },
            artist = artists.joinToString { it.name }.ifEmpty { null },
            status = when (status) {
                "SCHEDULED" -> SManga.Status.ONGOING
                "COMPLETED" -> SManga.Status.COMPLETED
                "PAUSED" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            // Most sites only mark the episodes
            contentRating = if (isAdult || episodes.any { it.isAdult }) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder().description(synopsis).build(),
            genres = genres.map { it.name }.distinct(),
            extraInfo = listOf(SManga.ExtraInfo(scheduleLabel, days.map { it.name })),
            stats = SManga.Stats(views = viewCount, followers = favoriteCount),
            readingMode = if (type == TypeFilter.WEBTOON && !isEpub) SManga.ReadingMode.LongStrip else null,
            memo = buildJsonObject { put(MEMO_ID, id) },
        )
    }

    fun toSChapterList(unlocked: Set<String>, showPaid: Boolean) = episodes
        .filter { showPaid || !it.isPaid || it.alias in unlocked }
        .map { it.toSChapter(alias, title, it.alias in unlocked) }
        .asReversed()
}

@Serializable
class SeriesPageContentDto(val episodes: List<ContentEpisodeDto>)

@Serializable
class CreatorDto(val name: String, val type: String)

@Serializable
class TagDto(val name: String, val type: String)

@Serializable
class ContentEpisodeDto(
    val alias: String,
    private val title: String,
    private val subTitle: String?,
    private val openedAt: Long,
    private val isLogin: Boolean,
    val isAdult: Boolean,
    private val possessionCoin: Int,
    private val eventPossessionCoin: Int?,
    private val purchaseStatus: String?,
    private val thumbnails: List<ThumbnailDto>,
) {
    val isPaid get() = (eventPossessionCoin ?: possessionCoin) > 0 && (purchaseStatus == null || purchaseStatus == "NONE")

    private val name get() = listOf(title.trim(), subTitle.orEmpty().trim()).filter { it.isNotEmpty() }.joinToString(" - ")

    // Side stories and later seasons count from 1 again
    private fun getNumber(contentTitle: String): Double? {
        val label = title.trim().removePrefix(contentTitle.trim()).trim()
        return NUMBER_REGEX.find(label)?.groupValues?.get(1)?.toDouble() ?: if (name.any { it.isDigit() }) null else Double.NaN
    }

    fun toSChapter(contentAlias: String, contentTitle: String, isUnlocked: Boolean) = SChapter(
        url = "$contentAlias/$alias",
        name = name,
        number = getNumber(contentTitle),
        dateUpload = openedAt,
        thumbnail = thumbnails.find("COMMON")?.let { SChapter.Thumbnail(it, 460.0 / 280) },
        contentAccess = when {
            !isLogin && !isPaid -> SChapter.ContentAccess.Open
            isUnlocked -> SChapter.ContentAccess.Unlocked
            else -> SChapter.ContentAccess.Locked
        },
    )

    companion object {
        private val NUMBER_REGEX =
            Regex("""^[(（【]?(?:CAP|Ép\.|ตอนที่|제|第|Vol\.)?\s*([0-9]+(?:\.[0-9]+)?)\s*(?:$|[화話巻<(（)）【:]|-\s*[^\s0-9])""")
    }
}

@Serializable
class SearchDto(
    val contents: List<ListItemDto>,
    val hasNext: Boolean,
    val nextPagination: String?,
)

@Serializable
class DetailsBodyDto(
    private val contentsIds: String,
    private val contentsThumbnailType: String,
    private val contentsType: String,
)

@Serializable
class GenreDto(val id: Long?, val name: String, val internalName: String)

private const val NOVEL = "NOVEL"
