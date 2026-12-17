package eu.kanade.tachiyomi.multisrc.inkstory

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale
import kotlin.time.Instant

@Serializable
class CatalogueInput(
    private val size: Int,
    private val page: Int,
    private val sort: String? = null,
    private val orderBy: String? = null,
    private val readingRestriction: List<String>? = null,
    private val search: String? = null,
    private val relatedBookId: String? = null,
    private val labelsInclude: List<String>? = null,
    private val labelsExclude: List<String>? = null,
    private val strictLabelEqual: Boolean? = null,
    private val status: List<String>? = null,
    private val country: List<String>? = null,
    private val contentStatus: List<String>? = null,
    private val formats: List<String>? = null,
    private val averageRatingMin: Int? = null,
    private val averageRatingMax: Int? = null,
    private val yearMin: Int? = null,
    private val yearMax: Int? = null,
    private val chaptersCountMin: Int? = null,
    private val chaptersCountMax: Int? = null,
)

@Serializable
class BookInput(
    private val slug: String,
    private val createView: Boolean,
)

@Serializable
class ChapterInput(
    private val id: String,
    private val createView: Boolean,
)

@Serializable
class CatalogueDto(
    val total: Int,
    val books: List<BookDto>,
)

@Serializable
class BookDto(
    val id: String,
    private val slug: String,
    private val poster: String?,
    private val name: NameDto,
    private val altNames: List<AltNameDto> = emptyList(),
    private val description: String?,
    private val status: String?,
    private val country: String?,
    private val year: Int?,
    private val formats: List<String> = emptyList(),
    private val averageRating: Double?,
    private val ratingVotesCount: Int?,
    private val viewsCount: Int,
    private val likesCount: Int,
    private val labels: List<LabelDto> = emptyList(),
    private val relations: List<RelationDto> = emptyList(),
    private val externalLinks: List<String> = emptyList(),
) {
    fun toSManga(titleLanguage: String) = SManga.create().apply {
        url = slug
        title = name.title(titleLanguage)
        thumbnailUrl = poster
        memo = buildJsonObject { put("id", id) }
    }

    fun toSMangaDetails(titleLanguage: String) = toSManga(titleLanguage).apply {
        author = relations.publishers("AUTHOR")
        artist = relations.publishers("ARTIST")
        status = when (this@BookDto.status) {
            "ONGOING" -> SManga.Status.ONGOING
            "DONE" -> SManga.Status.COMPLETED
            "FROZEN" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        genres = buildList {
            formats.mapNotNullTo(this) { FORMATS[it] }
            labels.filter { it.kind == "GENRE" }.mapTo(this) { it.name }
            labels.filter { it.kind == "TAG" }.mapTo(this) { it.name }
        }.distinct()
        description = MarkdownDescription.Builder()
            .info(year?.toString(), COUNTRIES[country], "Просмотры ${viewsCount.compact()}", "Лайки ${likesCount.compact()}")
            .description(this@BookDto.description)
            .build()
        rating = SManga.Rating.of(averageRating?.takeIf { ratingVotesCount != 0 }, max = 10, votes = ratingVotesCount)
        extraInfo = listOf(
            SManga.ExtraInfo("Журнал", relations.publishers("MAGAZINE")),
            SManga.ExtraInfo("Издатель", relations.publishers("PUBLISHER")),
        )
        altTitles = (name.all + altNames.map { it.name }).filterNot { it == title }
        externalLinks = this@BookDto.externalLinks.mapNotNull { link -> link.toHttpUrlOrNull()?.let { SManga.ExternalLink(it.trackerName(), link) } }
    }
}

private fun List<RelationDto>.publishers(type: String) = filter { it.type == type }
    .map { it.publisher.name.trim() }
    .asReversed()
    .distinct()
    .joinToString()
    .ifEmpty { null }

private fun HttpUrl.trackerName(): String = host.removePrefix("www.").let { TRACKERS[it] ?: it }

@Serializable
class NameDto(
    private val ru: String?,
    private val en: String?,
    private val original: String?,
) {
    val all get() = listOfNotNull(ru, en, original)

    fun title(language: String) = when (language) {
        "en" -> en
        "original" -> original
        else -> ru
    } ?: all.first()
}

// Counts as the site shows them: 4.06M, 182k, 1.09k
private fun Int.compact(): String {
    val (value, suffix) = when {
        this >= 999_500 -> this / 1_000_000.0 to "M"
        this >= 1_000 -> this / 1_000.0 to "k"
        else -> return toString()
    }
    val decimals = when {
        value < 10 -> 2
        value < 100 -> 1
        else -> 0
    }
    return "%.${decimals}f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.') + suffix
}

@Serializable
class AltNameDto(
    val name: String,
)

@Serializable
class LabelDto(
    val kind: String,
    val name: String,
)

@Serializable
class RelationDto(
    val type: String,
    val publisher: PublisherDto,
)

@Serializable
class PublisherDto(
    val name: String,
)

@Serializable
class ChapterListDto(
    val branches: List<BranchDto>,
    val chapters: List<ChapterDto>,
)

@Serializable
class BranchDto(
    val id: String,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String,
    private val number: Double,
    private val volume: Double?,
    private val createdAt: String,
    val branchId: String,
    val publisherNames: String?,
) {
    val key get() = volume to number

    fun toSChapter(slug: String) = SChapter.create().apply {
        url = id
        name = listOfNotNull(this@ChapterDto.volume?.let { "Том ${it.toString().removeSuffix(".0")}" }, title).joinToString(" ")
        chapterNumber = this@ChapterDto.number.toFloat()
        dateUpload = Instant.tryParse(createdAt)
        scanlators = publisherNames.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        memo = buildJsonObject { put("slug", slug) }
    }
}

@Serializable
class ChapterPagesDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val index: Int,
    val image: String,
)

@Serializable
class LabelListItemDto(
    val id: String,
    val kind: String,
    val name: String,
)

@Serializable
class FilterData(
    val genres: List<Pair<String, String>>,
    val tags: List<Pair<String, String>>,
)

internal val FORMATS = mapOf(
    "FOURTH_KOMA" to "Ёнкома",
    "DOUJINSHI" to "Додзинси",
    "COMPILATION" to "Сборник",
    "COLORED" to "Цветной",
    "SINGLE" to "Сингл",
    "WEB" to "Веб",
    "WEBTOON" to "Вебтун",
    "ARTBOOK" to "Артбук",
    "LIGHT" to "Печать",
)

internal val COUNTRIES = mapOf(
    "JAPAN" to "Япония",
    "CHINA" to "Китай",
    "KOREA" to "Корея",
    "RUSSIA" to "Россия",
    "OTHER" to "Другая",
)

private val TRACKERS = mapOf(
    "mangaupdates.com" to "MangaUpdates",
    "mangabaka.org" to "MangaBaka",
    "shikimori.one" to "Shikimori",
    "shikimori.me" to "Shikimori",
    "myanimelist.net" to "MyAnimeList",
    "anilist.co" to "AniList",
)

@Serializable
class AnubisPageDto(val challenge: AnubisChallengeDto)

@Serializable
class AnubisChallengeDto(
    val id: String,
    val method: String,
    val randomData: String,
    val difficulty: Int,
)
