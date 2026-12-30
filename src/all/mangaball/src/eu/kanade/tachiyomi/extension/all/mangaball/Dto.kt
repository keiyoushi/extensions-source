package eu.kanade.tachiyomi.extension.all.mangaball

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
class SearchResponse(
    val data: List<MangaDto>,
    private val pagination: Pagination,
) {
    @Serializable
    class Pagination(
        private val page: Int,
        @SerialName("total_pages")
        private val totalPages: Int,
    ) {
        fun hasNextPage() = page < totalPages
    }

    fun toMangasPage() = MangasPage(data.mapNotNull { it.toSManga() }, pagination.hasNextPage())
}

@Serializable
class MangaDto(
    private val id: String,
    private val slug: String?,
    private val name: String?,
    private val image: ImageDto?,
) {
    fun toSManga(): SManga? {
        if (slug == null || name == null) return null

        return SManga.create().apply {
            url = slug
            title = name
            thumbnailUrl = image?.url
            memo = buildJsonObject { put("id", id) }
        }
    }
}

@Serializable
class TitleResponse(
    val data: TitleDto,
)

@Serializable
class TitleDto(
    private val id: String,
    private val slug: String,
    private val name: String,
    private val image: ImageDto?,
    private val description: List<String> = emptyList(),
    private val alternateName: List<String> = emptyList(),
    private val tags: List<TagDto> = emptyList(),
    private val author: List<AuthorDto> = emptyList(),
    private val status: String?,
    private val ratings: RatingsDto?,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = slug
        title = name
        thumbnailUrl = image?.url
        genres = tags.map { it.name }
        author = this@TitleDto.author.joinToString { it.name }
        description = MarkdownDescription.Builder()
            .separator()
            .apply { this@TitleDto.description.forEach { markdown(it) } }
            .build()
        rating = SManga.Rating.of(ratings?.takeIf { it.count > 0 }?.average, max = 10, votes = ratings?.count)
        altTitles = alternateName.filterNot { it.equals(name, ignoreCase = true) }
        memo = buildJsonObject { put("id", id) }
        this.status = when (this@TitleDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class RatingsDto(
    @SerialName("rating_average") val average: Double,
    @SerialName("total_rating") val count: Int,
)

@Serializable
class ImageDto(
    private val file: String?,
    @SerialName("cdn_mangadex")
    private val cdnMangadex: String?,
    @SerialName("cdn_mangaupdate")
    private val cdnMangaupdate: String?,
    @SerialName("cdn_mangaupdates")
    private val cdnMangaupdates: String?,
    private val cover: CoverDto?,
) {
    // Mirrors the site's getTitleImage priority: the self-hosted cover first, external mirrors only as fallbacks.
    val url: String?
        get() = cover?.url
            ?: listOf(file, cdnMangadex, cdnMangaupdate, cdnMangaupdates)
                .firstOrNull { !it.isNullOrBlank() }
}

@Serializable
class CoverDto(
    private val path: String?,
) {
    // `path` is a Windows-style relative path such as "<titleId>\\cover_123.jpg".
    val url: String?
        get() = path?.trim()
            ?.replace('\\', '/')
            ?.takeIf { it.isNotEmpty() }
            ?.let { if (it.startsWith("http")) it else COVER_BASE_URL + it }
}

@Serializable
class TagDto(
    val name: String,
)

@Serializable
class AuthorDto(
    val name: String,
)

@Serializable
class ChapterListResponse(
    val data: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val name: String?,
    private val number: Double?,
    private val volume: Float = 0f,
    private val lang: String,
    private val group: GroupDto?,
    @SerialName("created_at")
    private val createdAt: String?,
) {
    fun toSChapter(langs: List<String>): SChapter? {
        if (lang !in langs) return null

        val chapterName = name.orEmpty().trim()

        return SChapter.create().apply {
            url = id
            if (this@ChapterDto.volume > 0) {
                volume = this@ChapterDto.volume.toInt()
            }
            name = buildString {
                if (this@ChapterDto.volume > 0) {
                    append("Vol. ", this@ChapterDto.volume.toString().removeSuffix(".0"), " ")
                }
                val numberStr = this@ChapterDto.number.toString().removeSuffix(".0")
                if (chapterName.contains(numberStr)) {
                    append(chapterName)
                } else {
                    append("Ch. ", numberStr)
                    if (chapterName.isNotEmpty()) {
                        append(" ", chapterName)
                    }
                }
            }
            if (this@ChapterDto.number != null) {
                number = this@ChapterDto.number
            }
            dateUpload = dateFormat.tryParseDateTime(createdAt, ZoneOffset.UTC)
            scanlators = listOfNotNull(group?.name)
        }
    }
}

private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE_TIME

private const val COVER_BASE_URL = "https://bulbasaur.poke-black-and-white.net/covers/"

@Serializable
class GroupDto(
    val name: String,
)

@Serializable
class ChapterDetailResponse(
    val data: ChapterDetailData,
) {
    @Serializable
    class ChapterDetailData(
        val chapter: ChapterDetailDto,
    )
}

@Serializable
class ChapterDetailDto(
    @SerialName("title_id")
    val titleId: String?,
    val pages: List<String> = emptyList(),
)

@Serializable
class TitleIdRequest(
    @SerialName("title_id")
    private val titleId: String,
)

@Serializable
class ViewRequest(
    @SerialName("object_id")
    private val objectId: String,
    @SerialName("object_type")
    private val objectType: String,
)
