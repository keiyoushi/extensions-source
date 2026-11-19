package eu.kanade.tachiyomi.extension.all.komga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import org.apache.commons.text.StringSubstitutor

@Serializable
class PageWrapperDto<T>(
    val content: List<T>,
    val last: Boolean,
)

@Serializable
class LibraryDto(
    val id: String,
    val name: String,
)

@Serializable
class SeriesDto(
    val id: String,
    private val booksCount: Int,
    private val metadata: SeriesMetadataDto,
    private val booksMetadata: BookMetadataAggregationDto,
) {
    fun toSManga(apiRoot: String): SManga {
        val url = "$apiRoot/v1/series/$id"
        val roles = booksMetadata.authors.byRole()
        return SManga(
            url = url,
            title = metadata.title,
            altTitles = metadata.alternateTitles.map { it.title },
            thumbnailUrl = "$url/thumbnail",
            author = roles.names("writer"),
            artist = roles.names("penciller"),
            status = when (metadata.status) {
                "ENDED" -> if (metadata.totalBookCount != null && booksCount < metadata.totalBookCount) SManga.Status.PUBLISHING_FINISHED else SManga.Status.COMPLETED
                "ONGOING" -> SManga.Status.ONGOING
                "ABANDONED" -> SManga.Status.CANCELLED
                "HIATUS" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            language = metadata.language.ifBlank { null },
            contentRating = metadata.ageRating?.let {
                when {
                    it < 13 -> SManga.ContentRating.Everyone
                    it < 16 -> SManga.ContentRating.Teen
                    it < 18 -> SManga.ContentRating.Mature
                    else -> SManga.ContentRating.Adults
                }
            },
            description = MarkdownDescription.Builder()
                .description(metadata.summary.ifBlank { booksMetadata.summary })
                .build(),
            genres = (metadata.genres + metadata.tags + booksMetadata.tags).sorted().distinct(),
            externalLinks = metadata.links.map { SManga.ExternalLink(it.label, it.url) },
            extraInfo = listOf(
                SManga.ExtraInfo("Year", booksMetadata.releaseDate?.take(4)),
                SManga.ExtraInfo("Age rating", metadata.ageRating?.let { "$it+" }),
                SManga.ExtraInfo("Books", if (metadata.totalBookCount != null) "$booksCount / ${metadata.totalBookCount}" else booksCount.toString()),
                SManga.ExtraInfo("Publisher", metadata.publisher),
            ) + roles.otherRoles(),
        )
    }
}

@Serializable
class SeriesMetadataDto(
    val title: String,
    val status: String,
    val summary: String,
    val publisher: String,
    val language: String,
    val ageRating: Int?,
    val genres: Set<String>,
    val tags: Set<String>,
    val totalBookCount: Int?,
    val alternateTitles: List<AlternateTitleDto>,
    val links: List<WebLinkDto>,
)

@Serializable
class BookMetadataAggregationDto(
    val authors: List<AuthorDto>,
    val tags: Set<String>,
    val releaseDate: String?,
    val summary: String,
)

@Serializable
class AlternateTitleDto(val title: String)

@Serializable
class WebLinkDto(val label: String, val url: String)

@Serializable
class BookDto(
    val id: String,
    private val seriesTitle: String,
    private val created: String,
    private val sizeBytes: Long,
    private val size: String,
    val media: MediaDto,
    val metadata: BookMetadataDto,
) {
    fun toSManga(apiRoot: String): SManga {
        val url = "$apiRoot/v1/books/$id"
        val roles = metadata.authors.byRole()
        return SManga(
            url = url,
            title = metadata.title,
            thumbnailUrl = "$url/thumbnail",
            author = roles.names("writer"),
            artist = roles.names("penciller"),
            description = MarkdownDescription.Builder().description(metadata.summary).build(),
            genres = metadata.tags.toList(),
            externalLinks = metadata.links.map { SManga.ExternalLink(it.label, it.url) },
            extraInfo = listOf(
                SManga.ExtraInfo("Year", metadata.releaseDate?.take(4)),
                SManga.ExtraInfo("Pages", media.pagesCount.toString()),
            ) + roles.otherRoles(),
        )
    }

    fun toSChapter(url: String, isFromReadList: Boolean, mangaTitle: String, number: Double, nameTemplate: String) = SChapter(
        url = url,
        name = getChapterName(nameTemplate, isFromReadList, mangaTitle),
        number = number,
        scanlators = metadata.authors.filter { it.role == "translator" }.map { it.name },
        dateUpload = parseDate(metadata.releaseDate ?: created),
    )

    private fun getChapterName(template: String, isFromReadList: Boolean, mangaTitle: String): String {
        val values = hashMapOf(
            "title" to metadata.title,
            "seriesTitle" to seriesTitle,
            "number" to metadata.number,
            "createdDate" to created,
            "releaseDate" to metadata.releaseDate,
            "size" to size,
            "sizeBytes" to sizeBytes.toString(),
            "pages" to media.pagesCount.toString(),
        )
        val name = buildString {
            if (isFromReadList) {
                append(seriesTitle)
                append(" ")
            }
            append(StringSubstitutor(values, "{", "}").replace(template))
        }
        // Avoid the app trimming the name to empty
        return name.takeIf { it != mangaTitle } ?: "\u200B$mangaTitle"
    }

    // Text EPUBs have no pages
    val isReadable get() = media.mediaProfile != "EPUB" || media.epubDivinaCompatible
}

private fun List<AuthorDto>.byRole() = groupBy({ it.role }, { it.name })

private fun Map<String, List<String>>.names(role: String) = this[role]?.distinct()?.joinToString()

// Roles besides writer (author), penciller (artist) and translator (the scanlator)
private fun Map<String, List<String>>.otherRoles() = filterKeys { it != "writer" && it != "penciller" && it != "translator" }
    .map { (role, names) -> SManga.ExtraInfo(role.replaceFirstChar { it.titlecase() }, names.distinct()) }

@Serializable
class MediaDto(
    val mediaProfile: String,
    val epubDivinaCompatible: Boolean,
    val pagesCount: Int,
)

@Serializable
class PageDto(
    val number: Int,
    val mediaType: String,
)

@Serializable
class BookMetadataDto(
    val title: String,
    val summary: String,
    val number: String,
    val numberSort: Double,
    val releaseDate: String?,
    val authors: List<AuthorDto>,
    val tags: Set<String>,
    val links: List<WebLinkDto>,
)

@Serializable
class AuthorDto(
    val name: String,
    val role: String,
)

@Serializable
class CollectionDto(
    val id: String,
    val name: String,
    val ordered: Boolean,
)

@Serializable
class ReadListDto(
    private val id: String,
    private val name: String,
    private val summary: String,
) {
    fun toSManga(apiRoot: String): SManga {
        val url = "$apiRoot/v1/readlists/$id"
        return SManga(
            url = url,
            title = name,
            thumbnailUrl = "$url/thumbnail",
            description = MarkdownDescription.Builder().description(summary).build(),
        )
    }
}

@Serializable
class SearchDto(
    private val condition: ConditionDto,
    private val fullTextSearch: String? = null,
)

@Serializable
class ConditionDto(
    private val allOf: List<ConditionDto>? = null,
    private val anyOf: List<ConditionDto>? = null,
    private val deleted: OperatorDto<String>? = null,
    private val libraryId: OperatorDto<String>? = null,
    private val collectionId: OperatorDto<String>? = null,
    private val seriesId: OperatorDto<String>? = null,
    private val mediaStatus: OperatorDto<String>? = null,
    private val readStatus: OperatorDto<String>? = null,
    private val seriesStatus: OperatorDto<String>? = null,
    private val genre: OperatorDto<String>? = null,
    private val tag: OperatorDto<String>? = null,
    private val publisher: OperatorDto<String>? = null,
    private val language: OperatorDto<String>? = null,
    private val sharingLabel: OperatorDto<String>? = null,
    private val ageRating: OperatorDto<Int>? = null,
    private val releaseDate: OperatorDto<String>? = null,
    private val complete: OperatorDto<String>? = null,
    private val oneShot: OperatorDto<String>? = null,
    private val author: OperatorDto<AuthorMatchDto>? = null,
)

@Serializable
class OperatorDto<T>(
    private val operator: String,
    private val value: T? = null,
    private val dateTime: String? = null,
)

@Serializable
class AuthorMatchDto(private val name: String, private val role: String)
