package eu.kanade.tachiyomi.extension.all.komga

import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import org.apache.commons.text.StringSubstitutor

interface ConvertibleToSManga {
    fun toSManga(baseUrl: String): SManga
}

@Serializable
class PageWrapperDto<T>(
    val content: List<T>,
    val empty: Boolean,
    val first: Boolean,
    val last: Boolean,
    val number: Long,
    val numberOfElements: Long,
    val size: Long,
    val totalElements: Long,
    val totalPages: Long,
)

@Serializable
class LibraryDto(
    val id: String,
    val name: String,
)

@Serializable
class SeriesDto(
    val id: String,
    val libraryId: String,
    val name: String,
    val created: String?,
    val lastModified: String?,
    val fileLastModified: String,
    val booksCount: Int,
    val metadata: SeriesMetadataDto,
    val booksMetadata: BookMetadataAggregationDto,
) : ConvertibleToSManga {
    override fun toSManga(baseUrl: String) = SManga.create().apply {
        title = metadata.title
        url = "$baseUrl/api/v1/series/$id"
        thumbnailUrl = "$url/thumbnail"
        status = when {
            metadata.status == "ENDED" && metadata.totalBookCount != null && booksCount < metadata.totalBookCount -> SManga.Status.PUBLISHING_FINISHED
            metadata.status == "ENDED" -> SManga.Status.COMPLETED
            metadata.status == "ONGOING" -> SManga.Status.ONGOING
            metadata.status == "ABANDONED" -> SManga.Status.CANCELLED
            metadata.status == "HIATUS" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        genres = (metadata.genres + metadata.tags + booksMetadata.tags).sorted().distinct()
        description = metadata.summary.ifBlank { booksMetadata.summary }
        language = metadata.language.ifBlank { null }
        booksMetadata.authors.groupBy({ it.role }, { it.name }).let { map ->
            author = map["writer"]?.distinct()?.joinToString()
            artist = map["penciller"]?.distinct()?.joinToString()
        }
    }
}

@Serializable
class SeriesMetadataDto(
    val status: String,
    val created: String?,
    val lastModified: String?,
    val title: String,
    val titleSort: String,
    val summary: String,
    val summaryLock: Boolean,
    val readingDirection: String,
    val readingDirectionLock: Boolean,
    val publisher: String,
    val publisherLock: Boolean,
    val ageRating: Int?,
    val ageRatingLock: Boolean,
    val language: String,
    val languageLock: Boolean,
    val genres: Set<String>,
    val genresLock: Boolean,
    val tags: Set<String>,
    val tagsLock: Boolean,
    val totalBookCount: Int? = null,
)

@Serializable
class BookMetadataAggregationDto(
    val authors: List<AuthorDto> = emptyList(),
    val tags: Set<String> = emptySet(),
    val releaseDate: String?,
    val summary: String,
    val summaryNumber: String,

    val created: String,
    val lastModified: String,
)

@Serializable
class BookDto(
    val id: String,
    val seriesId: String,
    val seriesTitle: String,
    val name: String,
    val number: Float,
    val created: String?,
    val lastModified: String?,
    val fileLastModified: String,
    val sizeBytes: Long,
    val size: String,
    val media: MediaDto,
    val metadata: BookMetadataDto,
) : ConvertibleToSManga {
    fun getChapterName(template: String, isFromReadList: Boolean, mangaTitle: String): String {
        val values = hashMapOf(
            "title" to metadata.title,
            "seriesTitle" to seriesTitle,
            "number" to metadata.number,
            "createdDate" to created,
            "releaseDate" to metadata.releaseDate,
            "size" to size,
            "sizeBytes" to sizeBytes.toString(),
        )
        val sub = StringSubstitutor(values, "{", "}")

        return buildString {
            if (isFromReadList) {
                append(seriesTitle)
                append(" ")
            }

            append(sub.replace(template))
        }.takeIf {
            it != mangaTitle
        } ?: "\u200B$mangaTitle" // Avoid app trimming to empty
    }

    override fun toSManga(baseUrl: String) = SManga.create().apply {
        title = metadata.title
        url = "$baseUrl/api/v1/books/$id"
        thumbnailUrl = "$url/thumbnail"
        status = SManga.Status.UNKNOWN
        genres = metadata.tags.distinct()
        description = metadata.summary
        author = metadata.authors.joinToString { it.name }
        artist = author
    }
}

@Serializable
class MediaDto(
    val status: String,
    val mediaType: String,
    val pagesCount: Int,
    val mediaProfile: String = "DIVINA",
    val epubDivinaCompatible: Boolean = false,
)

@Serializable
class PageDto(
    val number: Int,
    val fileName: String,
    val mediaType: String,
)

@Serializable
class BookMetadataDto(
    val title: String,
    val titleLock: Boolean,
    val summary: String,
    val summaryLock: Boolean,
    val number: String,
    val numberLock: Boolean,
    val numberSort: Double,
    val numberSortLock: Boolean,
    val releaseDate: String?,
    val releaseDateLock: Boolean,
    val authors: List<AuthorDto>,
    val authorsLock: Boolean,
    val tags: Set<String>,
    val tagsLock: Boolean,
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
    val seriesIds: List<String>,
    val createdDate: String,
    val lastModifiedDate: String,
    val filtered: Boolean,
)

@Serializable
class ReadListDto(
    val id: String,
    val name: String,
    val summary: String,
    val bookIds: List<String>,
    val createdDate: String,
    val lastModifiedDate: String,
    val filtered: Boolean,
) : ConvertibleToSManga {
    override fun toSManga(baseUrl: String) = SManga.create().apply {
        title = name
        description = summary
        url = "$baseUrl/api/v1/readlists/$id"
        thumbnailUrl = "$url/thumbnail"
        status = SManga.Status.UNKNOWN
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
    private val readStatus: OperatorDto<String>? = null,
    private val seriesStatus: OperatorDto<String>? = null,
    private val genre: OperatorDto<String>? = null,
    private val tag: OperatorDto<String>? = null,
    private val publisher: OperatorDto<String>? = null,
    private val author: OperatorDto<AuthorMatchDto>? = null,
)

@Serializable
class OperatorDto<T>(private val operator: String, private val value: T? = null)

@Serializable
class AuthorMatchDto(private val name: String, private val role: String)
