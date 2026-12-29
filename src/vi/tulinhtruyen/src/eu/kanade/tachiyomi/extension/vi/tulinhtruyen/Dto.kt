package eu.kanade.tachiyomi.extension.vi.tulinhtruyen

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaListResponse(
    val data: List<MangaDto>,
    val total: Int,
    val offset: Int,
    val limit: Int,
)

@Serializable
class MangaDetailResponse(
    val data: MangaDto,
)

@Serializable
class TagListResponse(
    val data: List<TagDto>,
)

@Serializable
class MangaDto(
    private val id: String,
    private val attributes: MangaAttributes,
    private val relationships: List<RelationshipDto> = emptyList(),
) {
    fun toSManga(apiUrl: String): SManga = SManga(
        url = "/manga/$id",
        title = attributes.title.preferred(),
        thumbnailUrl = coverFileName(apiUrl, id),
    )

    fun toSManga(apiUrl: String, existingUrl: String): SManga {
        val genres = attributes.tags.mapNotNull { it.attributes.name["en"] ?: it.attributes.name["vi"] }
        val rating = when (attributes.contentRating?.lowercase()) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        }
        val originalLanguage = when (val code = attributes.originalLanguage) {
            null, "" -> null
            "zh-hk" -> "zh-HK"
            "pt-br" -> "pt-BR"
            "es-la" -> "es-419"
            else -> code
        }

        return SManga(
            url = existingUrl,
            title = attributes.title.preferred(),
            altTitles = attributes.altTitles.map { it.preferred() },
            thumbnailUrl = coverFileName(apiUrl, id),
            author = relationships.names("author"),
            artist = relationships.names("artist"),
            status = when (attributes.status) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = originalLanguage,
            contentRating = rating,
            description = attributes.description?.preferred(),
            genres = genres,
            externalLinks = attributes.links.orEmpty()
                .filter { (_, url) -> url.startsWith("http://") || url.startsWith("https://") }
                .map { (label, url) -> SManga.ExternalLink(label, url) },
            stats = SManga.Stats(views = attributes.views),
            extraInfo = listOfNotNull(
                attributes.year?.let { SManga.ExtraInfo("Năm phát hành", it.toString()) },
                (attributes.totalChapters ?: attributes.chapterCount)?.let { SManga.ExtraInfo("Số chương", it.toString()) },
                attributes.ownerGroupName?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                attributes.publicationDemographic?.takeIf { it.isNotBlank() }
                    ?.let { SManga.ExtraInfo("Đối tượng", it) },
            ),
        )
    }

    private fun coverFileName(apiUrl: String, mangaId: String): String? {
        val fileName = relationships
            .firstOrNull { it.type == "cover_art" }
            ?.attributes?.fileName
            ?: return null
        return if (fileName.startsWith("http")) {
            fileName
        } else {
            "$apiUrl/covers/$mangaId/$fileName"
        }
    }
}

@Serializable
class MangaAttributes(
    val title: Map<String, String>,
    val altTitles: List<Map<String, String>> = emptyList(),
    val description: Map<String, String>?,
    val status: String?,
    val originalLanguage: String?,
    val tags: List<TagDto> = emptyList(),
    val year: Int?,
    val contentRating: String?,
    val publicationDemographic: String?,
    val ownerGroupName: String?,
    val views: Long?,
    val chapterCount: Int?,
    val totalChapters: Int?,
    val links: Map<String, String>?,
)

@Serializable
class TagDto(
    val attributes: TagAttributes,
)

@Serializable
class TagAttributes(
    val name: Map<String, String>,
    val group: String?,
)

@Serializable
class RelationshipDto(
    val id: String?,
    val type: String,
    val attributes: RelationshipAttributes?,
)

@Serializable
class RelationshipAttributes(
    val fileName: String?,
    val name: String?,
    val username: String?,
)

private fun Map<String, String>.preferred(): String = this["vi"] ?: this["en"] ?: values.firstOrNull() ?: ""

private fun List<RelationshipDto>.names(type: String): String? = filter { it.type == type }
    .mapNotNull { it.attributes?.name }
    .distinct()
    .joinToString()
    .ifEmpty { null }

@Serializable
class ChapterListResponse(
    val data: List<ChapterDto>,
)

@Serializable
class ChapterDetailResponse(
    val data: ChapterDto,
)

@Serializable
class ChapterDto(
    val id: String,
    val attributes: ChapterAttributes,
    val relationships: List<RelationshipDto> = emptyList(),
) {
    fun toSChapter(): SChapter {
        val numberString = attributes.chapter?.takeIf { it.isNotBlank() && it != "null" }
        val chapterTitle = attributes.title?.takeIf { it.isNotBlank() && it != "null" }
        val name = when {
            numberString != null && chapterTitle != null -> "Chương $numberString: $chapterTitle"
            numberString != null -> "Chương $numberString"
            chapterTitle != null -> chapterTitle
            else -> "Chương"
        }
        return SChapter(
            url = "/at-home/server/$id",
            name = name,
            number = numberString?.toDoubleOrNull() ?: Double.NaN,
            scanlators = listOfNotNull(uploaderName()),
            dateUpload = Instant.tryParse(attributes.publishAt),
        )
    }

    private fun uploaderName(): String? {
        var name = relationships.firstOrNull { it.type == "scanlation_group" }?.attributes?.name
        if (name == null) {
            name = relationships.firstOrNull { it.type == "user" }?.attributes?.username
        }
        if (name.isNullOrBlank()) {
            name = attributes.uploaderName
        }
        return name
    }
}

@Serializable
class ChapterAttributes(
    val chapter: String?,
    val title: String?,
    val publishAt: String?,
    val uploaderName: String?,
)

@Serializable
class AtHomeResponse(
    val baseUrl: String?,
    val chapter: AtHomeChapter,
)

@Serializable
class AtHomeChapter(
    val hash: String,
    val data: List<String>,
)
