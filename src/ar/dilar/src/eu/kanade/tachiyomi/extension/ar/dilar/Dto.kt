package eu.kanade.tachiyomi.extension.ar.dilar

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonTransformingSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class SeriesListDto(
    val series: List<SeriesDto>,
    private val currentPage: Int,
    private val totalPages: Int,
) {
    val hasNextPage get() = currentPage < totalPages
}

@Serializable
class RankingsDto(
    val topSeries: List<SeriesDto>,
)

@Serializable
class SeriesDto(
    private val id: String,
    private val title: String,
    private val cover: String?,
    private val summary: String?,
    private val synonyms: Map<
        String,
        @Serializable(with = TitleListSerializer::class)
        List<String>,
        >?,
    private val rating: String?,
    @SerialName("rates_count") private val ratesCount: Int?,
    private val over17: Boolean = false,
    private val staff: List<StaffDto> = emptyList(),
    private val categories: List<NameDto> = emptyList(),
    @SerialName("translation_status") private val translationStatus: String?,
    private val seriesType: SeriesTypeDto?,
) {
    fun isNovel() = seriesType?.id == Dilar.NOVEL_TYPE

    private fun altTitles() = synonyms.orEmpty().values.flatten().filterNot { it.trim().equals(title.trim(), ignoreCase = true) }

    context(source: Dilar)
    fun toSManga() = SManga(
        url = "$id/$title",
        title = title,
        thumbnailUrl = cover?.let { source.createThumbnail(id, it) },
        author = staff.filter { it.staff?.role == "Author" }.joinToString { it.name }.ifEmpty { null },
        artist = staff.filter { it.staff?.role == "Artist" }.joinToString { it.name }.ifEmpty { null },
        rating = SManga.Rating.of(rating?.toDoubleOrNull(), max = 10, votes = ratesCount),
        description = MarkdownDescription.Builder()
            .description(summary)
            .build(),
        altTitles = altTitles(),
        genres = categories.map { it.name },
        status = when (translationStatus) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "cancelled" -> SManga.Status.CANCELLED
            "dropped" -> SManga.Status.DROPPED
            "licensed" -> SManga.Status.LICENSED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        contentRating = if (over17) SManga.ContentRating.Mature else null,
    )
}

@Serializable
class StaffDto(
    val name: String,
    @SerialName("Staff") val staff: RoleDto?,
)

@Serializable
class SeriesTypeDto(
    val id: String,
)

@Serializable
class RoleDto(val role: String?)

@Serializable
class SearchRequestDto(
    val query: String,
    val page: Int,
    val seriesType: IncludeExcludeDto<String>,
    val categories: IncludeExcludeDto<Int>,
    val oneshot: Boolean,
    val storyStatus: IncludeExcludeDto<String>,
    val translationStatus: IncludeExcludeDto<String>,
    val over17: Boolean?,
)

@Serializable
class IncludeExcludeDto<T>(
    val include: List<T>,
    val exclude: List<T>,
)

@Serializable
class CategoryGroupDto(
    val name: String,
    val categories: List<CategoryDto>,
)

@Serializable
class CategoryDto(
    val id: String,
    val name: String,
)

@Serializable
class SearchListDto(
    val rows: List<SeriesDto>,
    private val total: Int,
    private val page: Int,
    private val perPage: Int,
) {
    val hasNextPage get() = total > (page * perPage)
}

@Serializable
class ChapterListDto(
    val chapters: List<ChapterReleasesDto>,
)

@Serializable
class ChapterReleasesDto(
    val chapter: String,
    val releases: List<ReleaseDto>,
    val title: String?,
)

@Serializable
class ReleaseDto(
    private val id: String,
    @SerialName("created_at") private val createdAt: String?,
    private val teams: List<NameDto> = emptyList(),
    @SerialName("thumbnail_meta") private val thumbnailMeta: ThumbnailMetaDto?,
) {
    context(source: Dilar)
    fun toSChapter(chapter: ChapterReleasesDto, mangaUrl: String): SChapter {
        val number = chapter.chapter.removeSuffix(".00")
        return SChapter(
            url = "$mangaUrl/$number#$id",
            name = if (chapter.title.isNullOrEmpty()) number else "$number - ${chapter.title}",
            number = chapter.chapter.toDoubleOrNull() ?: Double.NaN,
            scanlators = teams.map { it.name },
            dateUpload = Instant.tryParse(createdAt),
            thumbnail = thumbnailMeta?.let {
                SChapter.Thumbnail(source.baseUrl.toHttpUrl().resolve(it.path)!!.toString(), it.width.toDouble() / it.height)
            },
        )
    }
}

@Serializable
class ThumbnailMetaDto(
    val path: String,
    val width: Int,
    val height: Int,
)

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class EnvelopeDto(
    @SerialName("v") val version: Int,
    @SerialName("e") val epoch: Int,
    @SerialName("epk") val serverKey: String,
    @SerialName("iv") val nonce: String,
    @SerialName("ct") val ciphertext: String,
    val tag: String,
)

@Serializable
class UnlockDto(
    val token: String,
)

@Serializable
class LinkUnlockStartDto(
    val grant: String,
    @SerialName("shortener_url") val shortenerUrl: String,
)

@Serializable
class LinkUnlockClaimDto(
    val grant: String,
    val ref: String,
)

@Serializable
class ReleaseContentDto(
    @SerialName("media_token") val mediaToken: String,
    @SerialName("assets_enc") val assetsEnc: AssetsEncDto?,
    val pages: List<PageDto>?,
    @SerialName("storage_key") val storageKey: String?,
)

@Serializable
class AssetsEncDto(
    @SerialName("e") val epoch: Int,
    @SerialName("s") val salt: String,
    @SerialName("iv") val nonce: String,
    @SerialName("ct") val ciphertext: String,
    val tag: String,
)

@Serializable
class ApiErrorDto(
    val code: String?,
)

@Serializable
class AssetsDto(
    val pages: List<PageDto>,
    @SerialName("storage_key") val storageKey: String,
)

@Serializable
class PageDto(
    val url: String,
    val order: Int,
)

// A language's titles come as a list, a single title or null
object TitleListSerializer : JsonTransformingSerializer<List<String>>(ListSerializer(String.serializer())) {
    override fun transformDeserialize(element: JsonElement) = when (element) {
        is JsonArray -> element
        JsonNull -> JsonArray(emptyList())
        else -> JsonArray(listOf(element))
    }
}
