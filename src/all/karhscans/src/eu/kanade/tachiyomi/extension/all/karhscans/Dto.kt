package eu.kanade.tachiyomi.extension.all.karhscans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class DataDto<T>(val data: T)

@Serializable
class ListDto<T>(val data: List<T>, val pagination: PaginationDto)

@Serializable
class PaginationDto(val hasNext: Boolean)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    private val publicSlug: String,
    private val description: String?,
    private val coverImage: String?,
    private val releaseStatus: String?,
    private val averageRating: Double?,
    private val ratingCount: Int?,
    private val categories: List<CategoryDto>,
) {
    fun toSManga(baseUrl: String, lang: String) = SManga(
        url = id,
        title = title,
        thumbnailUrl = coverImage?.let { baseUrl + it },
        description = MarkdownDescription.Builder().description(description).build(),
        genres = categories.map { if (lang == "ar") it.name else it.nameEn },
        status = when (releaseStatus) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        rating = if (ratingCount == 0) null else SManga.Rating.of(averageRating, max = 5, votes = ratingCount),
        memo = slugMemo(publicSlug),
    )
}

@Serializable
class CategoryDto(val name: String, val nameEn: String)

@Serializable
class LatestChapterDto(
    val mangaId: String,
    private val mangaTitle: String,
    private val mangaCover: String?,
    private val mangaPublicSlug: String,
    val mangaContentLocale: String,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = mangaId,
        title = mangaTitle,
        thumbnailUrl = mangaCover?.let { baseUrl + it },
        memo = slugMemo(mangaPublicSlug),
    )
}

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String?,
    private val chapterNumber: Double,
    private val views: Long?,
    private val createdAt: String?,
) {
    fun toSChapter(slug: String, lang: String): SChapter {
        val siteNumber = chapterNumber.toString().removeSuffix(".0")
        val label = if (lang == "ar") "الفصل" else "Chapter"
        return SChapter(
            url = id,
            name = if (title.isNullOrEmpty()) "$label $siteNumber" else "$label $siteNumber: $title",
            number = chapterNumber,
            dateUpload = Instant.tryParse(createdAt),
            stats = SChapter.Stats(views = views),
            memo = buildJsonObject {
                put("slug", slug)
                put("number", siteNumber)
            },
        )
    }
}

@Serializable
class PageDto(val imageUrl: String)

private fun slugMemo(slug: String) = buildJsonObject { put("slug", slug) }
