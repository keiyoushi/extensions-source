package eu.kanade.tachiyomi.multisrc.lezhincomics

import keiyoushi.lib.i18n.Intl
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Serializable
class ListDto<T>(
    val data: List<T>,
    val hasNext: Boolean = false,
)

@Serializable
class ContentDto(
    private val id: Long,
    private val alias: String,
    private val title: String,
    private val updatedAt: Long,
    private val artists: List<ArtistDto>,
    private val contentsState: String?,
    private val tags: List<String> = emptyList(),
    val adult: Boolean = false,
) {
    fun toSManga() = SManga(
        url = alias,
        title = title,
        thumbnailUrl = imageUrl(id, "images/tall", updatedAt),
        artist = artists.painters(),
        author = artists.authors(),
        status = parseStatus(contentsState),
        genres = tags,
    )
}

private fun parseStatus(state: String?) = when (state) {
    "scheduled" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    else -> SManga.Status.UNKNOWN
}

@Serializable
class ArtistDto(
    val name: String,
    val role: String,
)

private fun List<ArtistDto>.authors() = filter { it.role in AUTHOR_ROLES }.joinToString { it.name }.ifEmpty { null }

private fun List<ArtistDto>.painters() = filter { it.role in ARTIST_ROLES }.joinToString { it.name }.ifEmpty { null }

private val AUTHOR_ROLES = setOf("writer", "scripter", "original")
private val ARTIST_ROLES = setOf("writer", "painter")

private fun imageUrl(comicId: Long, path: String, updatedAt: Long) = "https://ccdn.lezhin.com/v2/comics".toHttpUrl().newBuilder()
    .addPathSegment(comicId.toString())
    .addPathSegments("$path.webp")
    .addQueryParameter("updated", updatedAt.toString())
    .build()
    .toString()

@Serializable
class ComicPageDto(
    private val content: ComicDto,
    private val episodes: List<EpisodeDto>,
) {
    fun related() = content.related.map { it.toSManga() }

    fun toSManga(alias: String, intl: Intl) = SManga(
        url = alias,
        title = content.display.title,
        thumbnailUrl = imageUrl(content.id, "images/tall", content.updatedAt),
        banner = imageUrl(content.id, "images/wide", content.updatedAt),
        artist = content.artists.painters(),
        author = content.artists.authors(),
        status = parseStatus(content.state),
        contentRating = when {
            content.isAdult -> SManga.ContentRating.Adults
            content.rating != ALL_AGES -> SManga.ContentRating.Teen
            else -> SManga.ContentRating.Everyone
        },
        description = MarkdownDescription.Builder()
            .info(content.display.schedule)
            .description(content.display.synopsis)
            .build(),
        genres = content.properties.tags,
        extraInfo = listOf(
            SManga.ExtraInfo(intl["notice"], content.display.notice),
            SManga.ExtraInfo(intl["publisher"], content.artists.filter { it.role == "publisher" }.map { it.name }),
            SManga.ExtraInfo(intl["copyright"], content.metadata?.copyright),
        ),
        stats = SManga.Stats(views = content.properties.viewCount, followers = content.properties.subscriptions),
        // Printed manga read right to left over two pages, everything else only scrolls
        readingMode = if (content.properties.isCrossView) SManga.ReadingMode.RightToLeft else SManga.ReadingMode.LongStrip,
    )

    fun toSChapters(alias: String, intl: Intl, signedIn: Boolean, showLocked: Boolean): List<SChapter> {
        val now = Clock.System.now().toEpochMilliseconds()
        return episodes.filter { showLocked || it.isFree(now) }.map { it.toSChapter(alias, content.id, intl, signedIn, now) }
    }
}

@Serializable
class ComicDto(
    val id: Long,
    val updatedAt: Long,
    val state: String,
    val rating: String = ALL_AGES,
    val isAdult: Boolean = false,
    val artists: List<ArtistDto>,
    val display: ComicDisplayDto,
    val properties: ComicPropertiesDto,
    val metadata: ComicMetadataDto?,
    val related: List<ContentDto> = emptyList(),
)

private const val ALL_AGES = "1"

@Serializable
class ComicDisplayDto(
    val title: String,
    val synopsis: String?,
    val schedule: String?,
    val notice: String?,
)

@Serializable
class ComicPropertiesDto(
    val tags: List<String>,
    val viewCount: Long?,
    val subscriptions: Long?,
    val isCrossView: Boolean = false,
)

@Serializable
class ComicMetadataDto(
    val copyright: String?,
)

@Serializable
class EpisodeDto(
    private val id: Long,
    @SerialName("name") private val key: String,
    private val coin: Int,
    private val updatedAt: Long,
    private val publishedAt: Long,
    private val freedAt: Long?,
    private val openedAt: Long?,
    private val display: EpisodeDisplayDto,
    private val properties: EpisodePropertiesDto,
) {
    // The site's reader rule
    fun isFree(now: Long) = coin == 0 || display.type == "p" || freedAt.isPast(now) || openedAt.isPast(now)

    // Everyone reads opened episodes, only signed-in readers the other free ones
    private fun access(signedIn: Boolean, now: Long) = when {
        properties.expired -> SChapter.ContentAccess.Locked
        openedAt.isPast(now) || (signedIn && isFree(now)) -> SChapter.ContentAccess.Open
        isFree(now) || properties.notForSale || freedAt == null -> SChapter.ContentAccess.Locked
        else -> SChapter.ContentAccess.Scheduled(Instant.fromEpochMilliseconds(freedAt))
    }

    fun toSChapter(alias: String, comicId: Long, intl: Intl, signedIn: Boolean, now: Long) = SChapter(
        url = "$alias/$key",
        name = display.name(intl),
        // Regular episodes ("g"); prologues, notices, epilogues and extras have no number
        number = if (display.type == "g") key.toDoubleOrNull() ?: Double.NaN else null,
        // The site's episode list shows when an episode became free
        dateUpload = freedAt?.takeIf { it.isPast(now) } ?: publishedAt,
        thumbnail = SChapter.Thumbnail(imageUrl(comicId, "episodes/$id/images/cover", updatedAt), 0.75),
        contentAccess = access(signedIn, now),
    )
}

// The site gives two hours of leeway on the free and open dates
private fun Long?.isPast(now: Long) = this != null && this < now + FREE_LEEWAY

private val FREE_LEEWAY = 2.hours.inWholeMilliseconds

@Serializable
class EpisodePropertiesDto(
    val expired: Boolean = false,
    val notForSale: Boolean = false,
)

@Serializable
class EpisodeDisplayDto(
    private val displayName: String,
    private val title: String?,
    val type: String,
) {
    fun name(intl: Intl): String {
        val title = title?.trim().orEmpty()
        return when {
            title.isEmpty() -> displayName
            title.repeats(displayName) -> title
            else -> intl.format("episode_name", displayName, title)
        }
    }

    // Titles like "429화", "Episode 77 (The End)", "프롤로그" or "외전 : ..." that already carry the display name
    private fun String.repeats(displayName: String): Boolean {
        if (displayName.any { !it.isDigit() }) return startsWith(displayName)
        return EPISODE_NUMBER.find(this)?.groupValues?.get(1)?.trimStart('0') == displayName.trimStart('0')
    }
}

private val EPISODE_NUMBER = Regex("""^(?:Episode )?(\d+)(?=화|\P{L}|$)""")

@Serializable
class ViewerStateDto(
    val episode: ViewerEpisodeDto,
    val media: MediaDto,
)

@Serializable
class ViewerEpisodeDto(
    val id: Long,
    val updatedAt: Long,
)

@Serializable
class MediaDto(
    val imageShuffle: Boolean,
    val scrollView: List<CutDto> = emptyList(),
    val pageView: List<CutDto> = emptyList(),
)

@Serializable
class CutDto(
    val path: String,
    val cutType: String?,
    val isGif: Boolean = false,
)

@Serializable
class PermissionDto(
    val isCollected: Boolean,
)

@Serializable
class SignedUrlDto(
    @SerialName("Policy") val policy: String,
    @SerialName("Signature") val signature: String,
    @SerialName("Key-Pair-Id") val keyPairId: String,
)

@Serializable
class GenreDto(
    val id: String,
    val label: String,
    val isAdult: Boolean = false,
)

@Serializable
class ErrorDto(
    val code: Int,
    val description: String,
)
