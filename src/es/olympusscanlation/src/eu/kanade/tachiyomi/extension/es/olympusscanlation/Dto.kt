package eu.kanade.tachiyomi.extension.es.olympusscanlation

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class RankingDto(
    val data: List<MangaDto>,
    @SerialName("current_page") private val currentPage: Int,
    @SerialName("last_page") private val lastPage: Int,
) {
    fun hasNextPage() = currentPage < lastPage
}

@Serializable
class PayloadSeriesDto(val data: PayloadSeriesDataDto)

@Serializable
class PayloadSeriesDataDto(
    val series: SeriesDto,
)

@Serializable
class SeriesDto(
    val data: List<MangaDto>,
    @SerialName("current_page") private val currentPage: Int,
    @SerialName("last_page") private val lastPage: Int,
) {
    fun hasNextPage() = currentPage < lastPage
}

@Serializable
class PayloadMangaDto(val data: List<MangaDto>)

@Serializable
class MangaDto(
    val id: Int,
    val name: String,
    val slug: String,
    private val cover: String? = null,
    val type: String? = null,
    private val summary: String? = null,
    private val status: MangaStatusDto? = null,
    private val genres: List<FilterDto>? = null,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id.toString(),
        title = name,
        thumbnailUrl = cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() },
    )

    fun toSMangaDetails(baseUrl: String) = SManga(
        url = id.toString(),
        title = name,
        thumbnailUrl = cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() },
        description = summary,
        genres = genres?.map { it.name.trim() }.orEmpty(),
        status = parseStatus(),
    )

    private fun parseStatus(): SManga.Status {
        val status = this.status ?: return SManga.Status.UNKNOWN
        return when (status.id) {
            1 -> SManga.Status.ONGOING
            3 -> SManga.Status.ON_HIATUS
            4 -> SManga.Status.COMPLETED
            5 -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class NewChaptersDto(
    val data: List<LatestMangaDto>,
    @SerialName("current_page") private val currentPage: Int,
    @SerialName("last_page") private val lastPage: Int,
) {
    fun hasNextPage() = currentPage < lastPage
}

@Serializable
class LatestMangaDto(
    val id: Int,
    private val name: String,
    val slug: String,
    private val cover: String? = null,
    val type: String? = null,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id.toString(),
        title = name,
        thumbnailUrl = cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() },
    )
}

@Serializable
class MangaDetailDto(
    var data: MangaDto,
)

@Serializable
class PayloadChapterDto(var data: List<ChapterDto>, val meta: MetaDto)

@Serializable
class ChapterDto(
    private val id: Int,
    private val name: String,
    @SerialName("published_at") private val date: String?,
) {
    fun toSChapter(mangaId: String) = SChapter.create().apply {
        name = "Capitulo ${this@ChapterDto.name}"
        url = "$mangaId/$id"
        dateUpload = Instant.tryParse(date)
    }
}

@Serializable
class MetaDto(val total: Int)

@Serializable
class MangaStatusDto(
    val id: Int,
)

@Serializable
class GenresStatusesDto(
    val genres: List<FilterDto>,
    val statuses: List<FilterDto>,
)

@Serializable
class FilterDto(
    val id: Int,
    val name: String,
)

@Serializable
class BookmarksWrapperDto(
    private val data: List<BookmarkDto> = emptyList(),
    val meta: BookmarksMetaDto,
) {
    fun getBookmarks() = data.filter { it.type == "comic" && it.id != null && it.slug != null }
}

@Serializable
class BookmarkDto(
    val id: Int?,
    val slug: String?,
    val type: String?,
)

@Serializable
class BookmarksMetaDto(
    @SerialName("current_page") private val currentPage: Int,
    @SerialName("last_page") private val lastPage: Int,
) {
    fun hasNextPage() = currentPage < lastPage
}
