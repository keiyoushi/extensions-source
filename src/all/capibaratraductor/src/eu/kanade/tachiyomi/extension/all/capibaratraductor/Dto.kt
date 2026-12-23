package eu.kanade.tachiyomi.extension.all.capibaratraductor

import keiyoushi.lib.i18n.Intl
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.round
import kotlin.time.Instant

@Serializable
class Data<T>(
    @SerialName("data") private val _data: T?,
    private val status: Boolean = true,
    private val message: String?,
    @SerialName("bloqueo") val lock: JsonElement?,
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
    private val requireLogin: Boolean = false,
    private val views: Long?,
    private val reviewStats: ReviewStatsDto?,
    private val chapterLabelMode: String?,
    val usersAlsoReadMangaCustomIds: String?,
    private val chapters: List<ChapterDto>?,
    private val organization: OrganizationDto?,
    private val jointSlug: String?,
    private val members: List<MemberDto>?,
) {
    fun toSManga(organizationSlug: String, intl: Intl, translate: (String) -> String) = SManga(
        url = "${manga.slug}/$organizationSlug",
        title = title,
        altTitles = listOfNotNull(alternativeTitle, manga.title),
        thumbnailUrl = imageUrl,
        banner = bannerUrl,
        author = manga.authors?.joinToString { it.name },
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
        ).plus(genres.orEmpty().map { it.name }).map(translate),
        externalLinks = listOf(
            SManga.ExternalLink("AniList", manga.anilistId?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", manga.malMangaId?.let { "https://myanimelist.net/manga/$it" }),
            SManga.ExternalLink("MyAnimeList (anime)", malAnimeUrl),
        ),
        extraInfo = listOf(
            SManga.ExtraInfo("MyAnimeList", mal?.score?.let { "★ $it" }),
            SManga.ExtraInfo(intl["anime"], if (hasAnime) intl["yes"] else null),
        ),
        trackers = SManga.Trackers(
            aniList = manga.anilistId?.toString(),
            myAnimeList = manga.malMangaId?.toString(),
        ),
        stats = SManga.Stats(views = views),
        readingMode = if (manga.bookType?.readType == "cascade") SManga.ReadingMode.LongStrip else null,
        memo = jointMemo(jointSlug),
    )

    fun toSChapters(mangaUrl: String, jointSlug: String?, showLocked: Boolean, isLoggedIn: Boolean, intl: Intl): List<SChapter> {
        val allChapters = chapters.orEmpty()
        // Hidden chapters keep their position in the volume
        val volumes = allChapters.groupBy { it.volumeNumber }

        return allChapters
            .filter { !it.isUnreleased && (showLocked || !it.isLocked) }
            .map { chapter ->
                chapter.toSChapter(
                    mangaUrl = mangaUrl,
                    label = chapter.label(chapterLabelMode, volumes[chapter.volumeNumber]!!, intl),
                    organizationName = organization?.name,
                    needsLogin = requireLogin && !isLoggedIn,
                    jointSlug = jointSlug,
                )
            }
    }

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
    val volumeNumber: Double?,
    private val isExtra: Boolean = false,
    private val releasedAt: String?,
    val isUnreleased: Boolean = false,
    private val views: Long?,
    private val jointId: Int?,
    private val uploadedByOrganization: OrganizationDto?,
    private val workedByOrganizations: List<OrganizationDto> = emptyList(),
    @SerialName("subs") private val subscription: SubscriptionDto?,
) {
    val isLocked get() = subscription?.isLocked == true

    // Extras are numbered from 100000, rounded to drop floating point noise
    private val shownNumber get() = if (isExtra) round((number - EXTRA_OFFSET) * 1000) / 1000 else displayNumber ?: number

    // The label on the site's series page, which counts the chapters inside each volume
    fun label(mode: String?, volumeChapters: List<ChapterDto>, intl: Intl): String {
        val chapterLabel = intl.format("chapter", shownNumber.label())
        return when {
            isExtra -> intl.format("extra", shownNumber.label())
            volumeNumber == null -> chapterLabel
            mode == "both" -> "${intl.format("volume", volumeNumber.label())} · $chapterLabel"
            mode == "volume" -> {
                val position = volumeChapters.count { it.number <= number }
                intl.format("volume", volumeNumber.label()) + if (volumeChapters.size > 1) " - $position" else ""
            }
            else -> chapterLabel
        }
    }

    fun toSChapter(mangaUrl: String, label: String, organizationName: String?, needsLogin: Boolean, jointSlug: String?): SChapter {
        val trimmedTitle = title.trim()
        val titleNumber = CHAPTER_TITLE_REGEX.matchEntire(trimmedTitle)?.groupValues?.get(1)?.toDoubleOrNull()

        return SChapter(
            url = "$number/$mangaUrl",
            name = if (trimmedTitle.isEmpty() || titleNumber == shownNumber || trimmedTitle.equals(label, ignoreCase = true)) label else "$label - $trimmedTitle",
            volume = volumeNumber?.toInt(),
            number = shownNumber.takeUnless { isExtra },
            scanlators = workedByOrganizations.map { it.name }
                .ifEmpty { listOfNotNull(uploadedByOrganization?.name ?: organizationName) },
            dateUpload = Instant.tryParse(releasedAt),
            contentAccess = when {
                isLocked -> subscription!!.contentAccess()
                needsLogin -> SChapter.ContentAccess.Locked
                else -> SChapter.ContentAccess.Open
            },
            stats = SChapter.Stats(views = views),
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
class SubscriptionDto(
    @SerialName("bloqueado") val isLocked: Boolean = false,
    @SerialName("cambiaEn") private val unlocksAt: Instant?,
) {
    fun contentAccess() = unlocksAt?.let { SChapter.ContentAccess.Scheduled(it) } ?: SChapter.ContentAccess.Locked
}

@Serializable
class FilterOptionDto(
    val name: String,
    val slug: String,
)

@Serializable
class FilterData(
    val scans: List<Pair<String, String>>,
    val genres: List<String>,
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

private const val EXTRA_OFFSET = 100_000

private val CHAPTER_TITLE_REGEX = Regex("""(?:(?:cap[ií]tulo|chapter)\s+)?([\d.]+)""", RegexOption.IGNORE_CASE)
