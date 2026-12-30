package eu.kanade.tachiyomi.extension.all.onisaga

import keiyoushi.lib.i18n.Intl
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import kotlin.time.Instant

@Serializable
class RpcBody<T>(val json: T)

@Serializable
class BrowseInput(
    private val limit: Int,
    @SerialName("q") private val query: String? = null,
    private val genres: Terms? = null,
    private val themes: Terms? = null,
    private val tags: Terms? = null,
    private val origin: List<String>? = null,
    private val form: List<String>? = null,
    private val status: List<String>? = null,
    private val demographic: List<String>? = null,
    private val ratings: List<String>? = null,
    private val year: YearRange? = null,
    private val languages: List<String>? = null,
    private val sort: String? = null,
) {
    var cursor: String? = null
}

@Serializable
class Terms(
    private val include: List<String>,
    private val exclude: List<String>,
)

@Serializable
class YearRange(
    private val from: Int? = null,
    private val to: Int? = null,
)

@Serializable
class BrowseDto(
    val items: List<WorkDto>,
    val nextCursor: String?,
)

@Serializable
class WorkDto(
    val slug: String,
    private val title: String,
    private val coverUrl: String?,
    val contentRating: String?,
) {
    fun toSManga(baseUrl: HttpUrl) = SManga(
        url = "/title/$slug",
        title = title,
        thumbnailUrl = coverUrl?.toCoverUrl(baseUrl),
    )
}

// Adult covers come as paths on the main host, the only one that gets the age statement's cookie.
// 480 is the largest width the site's own pages ask for; without a width there is no cover.
private fun String.toCoverUrl(baseUrl: HttpUrl) = baseUrl.newBuilder(this)
    ?.setQueryParameter("w", "480")
    ?.toString()

@Serializable
class TitleInput(
    private val slug: String,
    private val lang: String? = null,
    private val stream: String? = null,
    private val chapters: String? = null,
    private val order: String? = null,
    @SerialName("cc") private val cursor: String? = null,
    private val tab: String? = null,
)

@Serializable
class TitleDto(
    val slug: String,
    private val title: String,
    private val coverUrl: String?,
    val model: TitleModelDto,
) {
    fun toSManga(baseUrl: HttpUrl, intl: Intl): SManga {
        val detail = model.detail
        return SManga(
            url = "/title/$slug",
            title = title,
            altTitles = detail.titles.map { it.title }.distinct() - title,
            thumbnailUrl = coverUrl?.toCoverUrl(baseUrl),
            banner = "${baseUrl}api/covers/$slug?variant=banner&w=1280".takeIf { model.art.banner },
            author = detail.creditedAs("story", "story_and_art", "original_creator"),
            artist = detail.creditedAs("art", "story_and_art"),
            status = when (detail.publicationStatus) {
                "releasing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                "announced" -> SManga.Status.UPCOMING
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = detail.originalLanguage,
            contentRating = when (detail.contentRating) {
                "safe" -> SManga.ContentRating.Everyone
                "suggestive" -> SManga.ContentRating.Teen
                "mature" -> SManga.ContentRating.Mature
                "explicit" -> SManga.ContentRating.Adults
                else -> null
            },
            description = MarkdownDescription.Builder()
                .markdown(detail.synopsis)
                .markdown(detail.background?.let { "**${intl["background"]}**\n\n$it" })
                .build(),
            genres = listOfNotNull(
                ORIGINS.firstOrNull { it.second == detail.origin }?.first,
                SPECIAL_FORMATS.firstOrNull { it.second == detail.form }?.first,
            ) +
                detail.terms.filterNot { it.spoiler }.map { it.name },
            extraInfo = listOf(
                SManga.ExtraInfo(intl["first_published"], detail.startDate?.toPrecision(detail.startPrecision)),
                SManga.ExtraInfo(intl["last_published"], detail.endDate?.toPrecision(detail.endPrecision)),
                SManga.ExtraInfo(intl["original_publisher"], detail.organizationsAs("original_publisher")),
                SManga.ExtraInfo(intl["serialization"], detail.organizationsAs("serialized_in")),
                SManga.ExtraInfo(intl["licensor"], detail.organizationsAs("licensor")),
            ),
            externalLinks = detail.externalIds.mapNotNull {
                when (it.namespace) {
                    "mangadex" -> SManga.ExternalLink("MangaDex", "https://mangadex.org/title/${it.value}")
                    "ann" -> SManga.ExternalLink("Anime News Network", "https://www.animenewsnetwork.com/encyclopedia/manga.php?id=${it.value}")
                    else -> null
                }
            },
            trackers = detail.externalIds.associate { it.namespace to it.value }.let {
                SManga.Trackers(
                    aniList = it["anilist"],
                    animePlanet = it["animeplanet"],
                    bangumi = it["bangumi"],
                    kitsu = it["kitsu"],
                    mangaBaka = it["mangabaka"],
                    mangaUpdates = it["mangaupdates"],
                    myAnimeList = it["mal"],
                    shikimori = it["shikimori"],
                )
            },
            readingMode = SManga.ReadingMode.LongStrip.takeIf { detail.layout == "vertical_strip" },
        )
    }
}

@Serializable
class TitleModelDto(
    val art: ArtDto,
    val detail: DetailDto,
    val options: OptionsDto,
    val scope: ScopeDto,
    val list: ChapterListDto?,
    val related: RelatedDto?,
)

@Serializable
class ArtDto(val banner: Boolean)

@Serializable
class DetailDto(
    val origin: String?,
    val form: String?,
    val layout: String?,
    @SerialName("original_language") val originalLanguage: String?,
    @SerialName("publication_status") val publicationStatus: String?,
    @SerialName("start_date") val startDate: String?,
    @SerialName("start_precision") val startPrecision: String?,
    @SerialName("end_date") val endDate: String?,
    @SerialName("end_precision") val endPrecision: String?,
    @SerialName("synopsis_md") val synopsis: String?,
    @SerialName("content_rating") val contentRating: String?,
    val titles: List<TitleNameDto>,
    val terms: List<TermDto>,
    val relations: List<WorkDto>,
    private val descriptions: List<DescriptionDto>,
    private val credits: List<RoleDto>,
    private val organizations: List<RoleDto>,
    @SerialName("external_ids") val externalIds: List<ExternalIdDto>,
) {
    val background get() = descriptions.firstOrNull { it.kind == "background" }?.body

    fun creditedAs(vararg roles: String) = credits.filter { it.role in roles }.map { it.name }.distinct().joinToString().ifEmpty { null }

    fun organizationsAs(role: String) = organizations.filter { it.role == role }.map { it.name }.distinct()
}

// Dates known only to the year or month come with the first day of it
private fun String.toPrecision(precision: String?) = when (precision) {
    "year" -> take(4)
    "month" -> take(7)
    else -> this
}

@Serializable
class DescriptionDto(
    val kind: String,
    val body: String,
)

@Serializable
class TitleNameDto(val title: String)

@Serializable
class TermDto(
    val name: String,
    val spoiler: Boolean,
)

@Serializable
class RoleDto(
    val name: String,
    val role: String,
)

@Serializable
class ExternalIdDto(
    val namespace: String,
    val value: String,
)

@Serializable
class RelatedDto(val items: List<WorkDto>)

@Serializable
class OptionsDto(
    val languages: List<LanguageDto>,
    val groups: List<GroupDto>,
)

@Serializable
class ScopeDto(
    val streamId: String,
    val language: String,
)

/** A language of a title in one of its numberings ("streams"). */
@Serializable
class LanguageDto(
    val streamId: String,
    val language: String,
    val readableUnits: Int,
)

@Serializable
class GroupDto(
    val id: String,
    val name: String,
)

@Serializable
class ChapterListDto(val rows: ChapterRowsDto)

@Serializable
class ChapterRowsDto(
    val items: List<ChapterDto>,
    val nextCursor: String?,
)

@Serializable
class ChapterDto(
    val id: String,
    val storyOrder: Double,
    private val kind: String,
    private val number: Double?,
    private val label: String,
    private val title: String?,
    private val volume: String?,
    private val selection: SelectionDto,
) {
    // Cleaned the way the site does: titles often repeat the label or its number ("Vol 1 - Chap 1", "Ep. 45 - Blunder")
    private val name: String get() {
        if (title == null || GENERIC_TITLE_REGEX.matches(title)) return label
        val numberPrefix = NUMBER_PREFIX_REGEX.find(title)?.takeIf { number == null || it.groupValues[1].toDouble() == number }
        val ownTitle = when {
            numberPrefix != null -> title.drop(numberPrefix.value.length)
            title.startsWith(label, ignoreCase = true) && title.getOrNull(label.length)?.isLetterOrDigit() != true -> title.drop(label.length).trimStart(*SEPARATORS)
            else -> title
        }
        return if (ownTitle.isEmpty() || ownTitle.equals(label, ignoreCase = true)) label else "$label: $ownTitle"
    }

    fun toSChapters(slug: String, groupNames: Map<String, String>, showLanguage: Boolean) = selection.candidates.map { release ->
        val groups = release.groupIds.mapNotNull { groupNames[it] }
            .ifEmpty { listOfNotNull("Official".takeIf { release.releaseKind == "official" }) }
        val language = release.language.uppercase()
        SChapter(
            url = "/read/$slug/${release.id}",
            name = name,
            volume = volume?.toIntOrNull(),
            // Side stories are numbered apart from the chapters
            number = number.takeIf { kind != "side_story" },
            scanlators = when {
                !showLanguage -> groups
                groups.isEmpty() -> listOf(language)
                else -> listOf("$language - ${groups.joinToString()}")
            },
            dateUpload = Instant.tryParse(release.readableAt),
            language = release.language.takeIf { showLanguage },
        )
    }
}

@Serializable
class SelectionDto(val candidates: List<ReleaseDto>)

@Serializable
class ReleaseDto(
    val id: String,
    val language: String,
    val groupIds: List<String>,
    val releaseKind: String,
    val readableAt: String?,
)

@Serializable
class ReleaseInput(
    private val slug: String,
    private val releaseId: String,
)

/** [slug] is the title's new one when it was renamed, and [bootstrap] is `null` then. */
@Serializable
class ReaderDto(
    val slug: String?,
    val bootstrap: BootstrapDto?,
)

@Serializable
class BootstrapInput(private val releaseId: String)

@Serializable
class BootstrapDto(private val manifest: ManifestDto) {
    val pages get() = manifest.pages
}

@Serializable
class ManifestDto(val pages: List<PageDto>)

@Serializable
class PageDto(
    val assetId: String,
    val url: String,
)

private val GENERIC_TITLE_REGEX = Regex("""(?:vol(?:ume)?\.?\s*\d+(?:\.\d+)?\s*[-:,]?\s*)?ch(?:ap(?:ter)?)?\.?\s*\d+(?:\.\d+)?""", RegexOption.IGNORE_CASE)
private val NUMBER_PREFIX_REGEX = Regex("""^(?:chapter|chap|ch|episode|ep)\.?\s*(\d+(?:\.\d+)?)(?:\s*[-–—:·|,.]\s*|\s+|$)""", RegexOption.IGNORE_CASE)
private val SEPARATORS = charArrayOf(' ', '-', '–', '—', ':', '·', '|', ',', '.')
