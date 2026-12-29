package eu.kanade.tachiyomi.extension.vi.suicaodex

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
class ListResponse<T>(
    val data: List<T>,
    val meta: Meta,
)

@Serializable
class Meta(
    val page: Int,
    val limit: Int,
    val total: Int,
    val totalPages: Int,
)

@Serializable
class TagDto(
    val id: String,
    val group: String,
    val name: String,
)

@Serializable
class MangaStatisticsDto(
    val views: Long?,
    val follows: Long?,
    val comments: Long?,
)

@Serializable
class PersonDto(
    val id: String,
    val name: String,
)

@Serializable
class CoverDto(
    val url: String,
)

@Serializable
class GroupDto(
    val name: String,
)

@Serializable
class MangaDto(
    val id: String,
    val slug: String,
    val title: String,
    val description: String?,
    val status: String?,
    val year: Int?,
    val cover: CoverDto?,
    val tags: List<TagDto> = emptyList(),
    val authors: List<PersonDto> = emptyList(),
    val artists: List<PersonDto> = emptyList(),
    val alternativeTitles: Map<String, List<String>> = emptyMap(),
    val statistics: MangaStatisticsDto?,
    val groups: List<GroupDto> = emptyList(),
    val contentRating: String?,
    @SerialName("originalLanguage") val originalLanguageCode: String?,
) {
    fun toSManga(): SManga {
        val genreNames = tags.map { it.name }
        val altTitles = alternativeTitles.values.flatten()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }
            .distinct()
        val rating = when (contentRating?.lowercase()) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        }
        return SManga(
            url = id,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = cover?.url,
            author = authors.joinToString { it.name }.ifEmpty { null },
            artist = artists.joinToString { it.name }.ifEmpty { null },
            status = parseStatus(status),
            originalLanguage = originalLanguageCode?.takeIf { it.isNotBlank() && it != "und" },
            contentRating = rating,
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            genres = genreNames,
            stats = SManga.Stats(views = statistics?.views, followers = statistics?.follows),
            extraInfo = listOfNotNull(
                year?.let { SManga.ExtraInfo("Năm phát hành", it.toString()) },
                groups.map { it.name }.distinct().takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
            memo = buildJsonObject { put("slug", slug) },
        )
    }

    fun toListSManga(): SManga = SManga(
        url = id,
        title = title,
        thumbnailUrl = cover?.url,
        memo = buildJsonObject { put("slug", slug) },
    )
}

@Serializable
class ChapterDto(
    val id: String,
    val title: String?,
    val language: String?,
    val volume: String?,
    val number: String?,
    val publishedAt: String?,
    val groups: List<GroupDto> = emptyList(),
    val statistics: ChapterStatisticsDto?,
) {
    fun toSChapter(): SChapter {
        val chapterName = buildString {
            volume?.let { append("Vol. $it ") }
            number?.let { append("Ch. $it") }
            title?.takeIf { it.isNotBlank() }?.let {
                if (isNotEmpty()) append(" - ")
                append(it)
            }
            if (isEmpty()) append("Chapter")
        }
        return SChapter(
            url = id,
            name = chapterName,
            number = number?.toDoubleOrNull() ?: Double.NaN,
            scanlators = groups.map { it.name },
            dateUpload = Instant.tryParse(publishedAt),
            stats = SChapter.Stats(views = statistics?.views),
        )
    }
}

@Serializable
class ChapterStatisticsDto(
    val views: Long?,
    val comments: Long?,
)

@Serializable
class ChapterMangaRef(
    val id: String,
    val slug: String,
    val title: String,
    val cover: CoverDto?,
)

@Serializable
class PageDto(
    val position: Int,
    val url: String?,
    val replicaUrl: String?,
)

@Serializable
class ChapterDetailDto(
    val id: String,
    val manga: ChapterMangaRef?,
    val pages: List<PageDto> = emptyList(),
)

private fun parseStatus(status: String?): SManga.Status = when (status) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    "cancelled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}
