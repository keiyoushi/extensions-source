package eu.kanade.tachiyomi.extension.all.seanime

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import keiyoushi.utils.tryParseZonedDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
class ResultDto<T>(
    private val data: T?,
    val error: String?,
    // The web framework's own errors, such as a crash in a handler
    private val message: String?,
) {
    val value: T get() = data ?: throw Exception(error ?: message ?: "Seanime sent no data")
}

@Serializable
class StatusDto(private val settings: SettingsDto?) {
    val defaultProvider get() = settings?.manga?.defaultMangaProvider

    val adultContent get() = settings?.anilist?.enableAdultContent == true
}

@Serializable
class SettingsDto(
    val manga: MangaSettingsDto?,
    val anilist: AnilistSettingsDto?,
)

@Serializable
class AnilistSettingsDto(val enableAdultContent: Boolean)

@Serializable
class MangaSettingsDto(val defaultMangaProvider: String?)

// The server sends an empty list as null
@Serializable
class CollectionDto(val lists: List<CollectionListDto>?)

@Serializable
class CollectionListDto(
    val status: String?,
    val entries: List<CollectionEntryDto>?,
)

@Serializable
class CollectionEntryDto(val media: MediaDto)

@Serializable
class ListPageDto(@SerialName("Page") private val page: PageDto) {
    val media get() = page.media.orEmpty()

    val hasNextPage get() = page.pageInfo.hasNextPage
}

@Serializable
class PageDto(
    val media: List<MediaDto>?,
    val pageInfo: PageInfoDto,
)

@Serializable
class PageInfoDto(val hasNextPage: Boolean)

@Serializable
class ListQueryDto(
    private val page: Int,
    private val perPage: Int,
    private val search: String?,
    private val sort: List<String>,
    private val status: List<String>?,
    private val genres: List<String>?,
    private val tags: List<String>?,
    private val year: Int?,
    private val countryOfOrigin: String?,
    private val format: String?,
    val isAdult: Boolean,
)

@Serializable
class EntryDto(val media: MediaDto)

@Serializable
class EntryDetailsDto(
    private val recommendations: RecommendationsDto?,
    private val relations: RelationsDto?,
) {
    // The site's entry page lists the manga relations, then the recommendations
    val related: List<MediaDto>
        get() = relations?.edges.orEmpty().map { it.node }.filter { it.type == "MANGA" } +
            recommendations?.edges.orEmpty().mapNotNull { it.node.mediaRecommendation }
}

@Serializable
class RecommendationsDto(val edges: List<RecommendationEdgeDto>?)

@Serializable
class RecommendationEdgeDto(val node: RecommendationDto)

@Serializable
class RecommendationDto(val mediaRecommendation: MediaDto?)

@Serializable
class RelationsDto(val edges: List<RelationEdgeDto>?)

@Serializable
class RelationEdgeDto(val node: MediaDto)

@Serializable
class MediaDto(
    // Manga from Seanime's custom sources have ids from 2^31 up
    val id: Long,
    val type: String?,
    private val idMal: Int?,
    private val siteUrl: String?,
    private val status: String?,
    private val format: String?,
    private val chapters: Int?,
    private val volumes: Int?,
    private val synonyms: List<String>?,
    private val countryOfOrigin: String?,
    private val meanScore: Int?,
    private val description: String?,
    val genres: List<String>?,
    private val title: TitleDto,
    private val coverImage: CoverImageDto?,
    private val startDate: DateDto?,
) {
    val titles get() = listOfNotNull(title.userPreferred, title.romaji, title.english, title.native) + synonyms.orEmpty()

    fun toSManga() = SManga(
        url = id.toString(),
        title = titles.first(),
        thumbnailUrl = coverImage?.extraLarge,
    )

    fun toSMangaDetails(): SManga {
        val manga = toSManga()
        val formatName = format?.let { FORMATS[it] }
        manga.description = MarkdownDescription.Builder()
            .info(
                formatName,
                countryOfOrigin?.let { COUNTRIES[it] },
            )
            .description(description?.let { Jsoup.parseBodyFragment(it).body() })
            .build()
        manga.extraInfo = listOf(
            SManga.ExtraInfo("Year", startDate?.year?.toString()),
            SManga.ExtraInfo("Chapters", chapters?.toString()),
            SManga.ExtraInfo("Volumes", volumes?.toString()),
        )
        manga.rating = SManga.Rating.of(meanScore?.div(10.0), max = 10)
        manga.originalLanguage = when (countryOfOrigin) {
            "JP" -> "ja"
            "KR" -> "ko"
            "CN" -> "zh"
            "TW" -> "zh-Hant"
            else -> null
        }
        manga.altTitles = titles.filter { it != manga.title }
        manga.externalLinks = listOf(
            SManga.ExternalLink("AniList", siteUrl),
            SManga.ExternalLink("MyAnimeList", idMal?.let { "https://myanimelist.net/manga/$it" }),
        )
        manga.trackers = SManga.Trackers(aniList = id.toString().takeIf { siteUrl?.startsWith("https://anilist.co/") == true }, myAnimeList = idMal?.toString())
        manga.genres = (listOfNotNull(formatName) + genres.orEmpty())
        manga.status = when (status) {
            "RELEASING" -> SManga.Status.ONGOING
            "FINISHED" -> SManga.Status.COMPLETED
            "CANCELLED" -> SManga.Status.CANCELLED
            "HIATUS" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        manga.initialized = true
        return manga
    }
}

@Serializable
class TitleDto(
    val english: String?,
    val native: String?,
    val romaji: String?,
    val userPreferred: String?,
)

@Serializable
class CoverImageDto(val extraLarge: String?)

@Serializable
class DateDto(val year: Int?)

@Serializable
class ProviderDto(
    val id: String,
    val name: String,
    private val settings: ProviderSettingsDto,
) {
    val multiScanlator get() = settings.supportsMultiScanlator

    val multiLanguage get() = settings.supportsMultiLanguage
}

@Serializable
class ProviderSettingsDto(
    val supportsMultiScanlator: Boolean,
    val supportsMultiLanguage: Boolean,
)

@Serializable
class PreferencesDto(val entries: Map<String, EntryPreferenceDto>?)

@Serializable
class EntryPreferenceDto(
    val provider: String?,
    val filters: Map<String, ChapterFilterDto>?,
)

@Serializable
class ChapterFilterDto(
    val scanlators: List<String>?,
    val language: String?,
)

@Serializable
class ChaptersQueryDto(
    private val mediaId: Long,
    private val provider: String,
)

@Serializable
class ChapterContainerDto(val chapters: List<ChapterDto>?)

@Serializable
class ChapterDto(
    val id: String,
    private val url: String,
    private val title: String,
    private val chapter: String,
    val scanlator: String?,
    val language: String?,
    private val updatedAt: String?,
) {
    fun toSChapter(mediaId: Long, provider: String, label: String?) = SChapter(
        url = id,
        // The site shows the number next to the title, which some providers leave without one
        name = if (chapter.isEmpty() || title.any(Char::isDigit)) title else listOf("Chapter $chapter", title).filter { it.isNotEmpty() }.joinToString(" - "),
        number = chapter.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(label),
        dateUpload = when {
            updatedAt == null -> 0L
            'T' in updatedAt -> DATE_TIME_FORMAT.tryParseZonedDateTime(updatedAt)
            else -> DATE_FORMAT.tryParseDate(updatedAt, ZoneOffset.UTC)
        },
        memo = buildJsonObject {
            put(MEMO_MEDIA_ID, mediaId)
            put(MEMO_PROVIDER, provider)
            if (url.isNotEmpty()) put(MEMO_URL, url)
        },
    )
}

@Serializable
class PagesQueryDto(
    val mediaId: Long,
    val provider: String,
    private val chapterId: String,
)

@Serializable
class PageContainerDto(
    val pages: List<ChapterPageDto>?,
    val isDownloaded: Boolean,
)

@Serializable
class ChapterPageDto(
    val url: String,
    val headers: Map<String, String>?,
)

const val MEMO_MEDIA_ID = "mediaId"
const val MEMO_PROVIDER = "provider"
const val MEMO_URL = "url"

private val DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE

// Providers send a local date-time, some with an offset
private val DATE_TIME_FORMAT = DateTimeFormatter.ISO_DATE_TIME.withZone(ZoneOffset.UTC)
