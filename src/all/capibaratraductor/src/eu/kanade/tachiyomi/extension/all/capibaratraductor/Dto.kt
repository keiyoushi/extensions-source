package eu.kanade.tachiyomi.extension.all.capibaratraductor

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class Data<T>(
    @SerialName("data") private val _data: T?,
    private val status: Boolean = true,
    private val message: String?,
) {
    val data get() = if (status) _data!! else throw Exception(message)
}

@Serializable
class SeriesListDto(
    val items: List<SeriesListItemDto>,
    val maxPage: Int,
)

@Serializable
class SeriesListItemDto(
    private val manga: MangaSlugDto,
    private val imageUrl: String?,
    private val title: String,
    private val organization: OrganizationDto,
    @SerialName("_jointSlug") private val jointSlug: String?,
) {
    fun toSManga() = SManga(
        url = "${manga.slug}/${organization.slug}",
        title = title,
        thumbnailUrl = imageUrl,
        memo = jointMemo(jointSlug),
    )
}

@Serializable
class SeriesDto(
    private val manga: MangaInfoDto,
    private val imageUrl: String?,
    private val bannerUrl: String?,
    private val title: String,
    private val status: String?,
    private val description: String?,
    private val shortDescription: String?,
    private val alternativeTitle: String?,
    private val genres: List<NameDto>?,
    private val mal: MalDto?,
    private val malAnimeUrl: String?,
    private val hasAnime: Boolean = false,
    private val isOneShot: Boolean = false,
    private val isNSFW: Boolean = false,
    private val views: Long?,
    private val reviewStats: ReviewStatsDto?,
    private val chapterLabelMode: String?,
    val usersAlsoReadMangaCustomIds: String?,
    private val chapters: List<ChapterDto>?,
    private val organization: OrganizationDto?,
    private val jointSlug: String?,
    private val members: List<MemberDto>?,
) {
    fun toSManga(organizationSlug: String) = SManga(
        url = "${manga.slug}/$organizationSlug",
        title = title,
        altTitles = listOfNotNull(alternativeTitle, manga.title),
        thumbnailUrl = imageUrl,
        banner = bannerUrl,
        author = manga.authors?.joinToString { it.name },
        artist = members?.takeIf { it.isNotEmpty() }?.joinToString { it.organization.name } ?: organization?.name,
        status = parseStatus(),
        originalLanguage = when (manga.bookType?.code) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        contentRating = if (isNSFW) SManga.ContentRating.Adults else null,
        rating = SManga.Rating.of(reviewStats?.average, 5, reviewStats?.count),
        description = MarkdownDescription.Builder().description(
            listOf(description, shortDescription, manga.description).firstOrNull { !it.isNullOrBlank() },
        ).build(),
        genres = listOfNotNull(
            manga.bookType?.name,
            manga.demography?.name,
            "Oneshot".takeIf { isOneShot },
        ).plus(genres.orEmpty().map { it.name }),
        externalLinks = listOf(
            SManga.ExternalLink("AniList", manga.anilistId?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", manga.malMangaId?.let { "https://myanimelist.net/manga/$it" }),
            SManga.ExternalLink("MyAnimeList (anime)", malAnimeUrl),
        ),
        extraInfo = listOf(
            SManga.ExtraInfo("MyAnimeList", mal?.score?.let { "★ $it" }),
            SManga.ExtraInfo("Anime", if (hasAnime) "Sí" else null),
        ),
        trackers = SManga.Trackers(
            aniList = manga.anilistId?.toString(),
            myAnimeList = manga.malMangaId?.toString(),
        ),
        stats = SManga.Stats(views = views),
        readingMode = if (manga.bookType?.readType == "cascade") SManga.ReadingMode.LongStrip else null,
        memo = jointMemo(jointSlug),
    )

    fun toSChapters(mangaUrl: String, jointSlug: String?) = chapters.orEmpty()
        .filter { !it.isUnreleased }
        .map { it.toSChapter(mangaUrl, chapterLabelMode, jointSlug) }

    fun leaderSlug() = members!!.first { it.role == "LEADER" }.organization.slug

    private fun parseStatus() = when (status?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "hiatus" -> SManga.Status.ON_HIATUS
        "finished", "completed" -> SManga.Status.COMPLETED
        "cancelled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }
}

const val MEMO_JOINT_SLUG = "jointSlug"

fun jointMemo(jointSlug: String?) = buildJsonObject {
    jointSlug?.let { put(MEMO_JOINT_SLUG, it) }
}

@Serializable
class MangaSlugDto(
    val slug: String,
)

@Serializable
class OrganizationDto(
    val name: String,
    val slug: String,
)

@Serializable
class MemberDto(
    val role: String,
    val organization: OrganizationDto,
)

@Serializable
class MangaInfoDto(
    val slug: String,
    val title: String?,
    val description: String?,
    val authors: List<NameDto>?,
    val anilistId: Int?,
    val malMangaId: Int?,
    val bookType: BookTypeDto?,
    val demography: NameDto?,
)

@Serializable
class BookTypeDto(
    val code: String,
    val name: String,
    @SerialName("default_read_type") val readType: String?,
)

@Serializable
class MalDto(
    val score: Float?,
)

@Serializable
class ReviewStatsDto(
    val average: Double?,
    val count: Int?,
)

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class ChapterDto(
    private val title: String,
    private val number: Double,
    private val displayNumber: Double?,
    private val volumeNumber: Double?,
    private val releasedAt: String?,
    val isUnreleased: Boolean = false,
    private val jointId: Int?,
) {
    fun toSChapter(mangaUrl: String, labelMode: String?, jointSlug: String?): SChapter {
        val shownNumber = displayNumber ?: number
        val chapterLabel = "Capítulo ${shownNumber.label()}"
        val label = when {
            labelMode == "volume" -> "Tomo ${(volumeNumber ?: shownNumber).label()}"
            labelMode == "both" && volumeNumber != null -> "Tomo ${volumeNumber.label()} · $chapterLabel"
            else -> chapterLabel
        }
        val trimmedTitle = title.trim()
        val titleNumber = CHAPTER_TITLE_REGEX.matchEntire(trimmedTitle)?.groupValues?.get(1)?.toDoubleOrNull()

        return SChapter(
            url = "$number/$mangaUrl",
            name = if (trimmedTitle.isEmpty() || titleNumber == shownNumber || trimmedTitle.equals(label, ignoreCase = true)) label else "$label - $trimmedTitle",
            number = shownNumber,
            dateUpload = Instant.tryParse(releasedAt),
            memo = buildJsonObject {
                jointId?.let {
                    put("jointId", it)
                    jointSlug?.let { slug -> put(MEMO_JOINT_SLUG, slug) }
                }
            },
        )
    }

    private fun Double.label() = toString().removeSuffix(".0")
}

@Serializable
class FilterOptionDto(
    val name: String,
    val slug: String,
)

@Serializable
class FilterData(
    val scans: List<Pair<String, String>>,
    val genres: List<Pair<String, String>>,
    val demographies: List<Pair<String, String>>,
)

@Serializable
class ScanListDto(
    val items: List<ScanDto>,
    private val page: Int,
    private val maxPage: Int,
) {
    fun hasNextPage() = page < maxPage
}

@Serializable
class ScanDto(
    val id: String,
    val name: String,
)

private val CHAPTER_TITLE_REGEX = Regex("""cap[ií]tulo\s+([\d.]+)""", RegexOption.IGNORE_CASE)
