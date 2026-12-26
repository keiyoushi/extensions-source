package eu.kanade.tachiyomi.extension.vi.cotruyenday

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SManga.Status
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.Normalizer
import kotlin.time.Instant

private val nonWord = Regex("[^a-z0-9]+")
private val combiningMarks = Regex("""\p{M}+""")

internal fun String.toSlug(): String = Normalizer.normalize(this, Normalizer.Form.NFD)
    .replace(combiningMarks, "")
    .replace('đ', 'd').replace('Đ', 'D')
    .lowercase()
    .replace(nonWord, "-")
    .trim('-')

@Serializable
class BootstrapResponse(
    val data: BootstrapData,
)

@Serializable
class BootstrapData(
    @SerialName("endpoint_api") val endpointApi: String,
)

@Serializable
class ListResponse(
    val data: ListData,
)

@Serializable
class ListData(
    val comics: List<ComicDto> = emptyList(),
    val page: Int = 1,
    val totalPage: Int = 1,
)

@Serializable
class ComicDto(
    val mangaId: Long,
    val mangaName: String,
    val coverImage: String?,
) {
    fun toSManga(): SManga = SManga(
        url = mangaId.toString(),
        title = mangaName,
        thumbnailUrl = coverImage,
        memo = buildJsonObject {
            put("mangaSlug", "${mangaName.toSlug()}-$mangaId")
        },
    )
}

@Serializable
class DetailResponse(
    val data: DetailDto,
)

@Serializable
class DetailDto(
    val mangaId: Long,
    val mangaName: String,
    val description: String?,
    val coverImage: String?,
    val bannerImg: String?,
    val status: String?,
    @SerialName("gender_text") val genreText: String?,
    val type: String?,
    @SerialName("full_tags") val fullTags: List<TagDto> = emptyList(),
    val publishedDate: String?,
    val totalView: Long?,
    val totalLike: Long?,
    val totalFollow: Long?,
    val partner: PartnerDto?,
) {
    fun toSManga(url: String): SManga {
        val allGenres = (fullTags.map { it.tagName } + listOfNotNull(genreText, type))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return SManga(
            url = url,
            title = mangaName,
            description = description?.trim()?.takeIf { it.isNotEmpty() }?.escapeMarkdown(),
            thumbnailUrl = coverImage,
            banner = bannerImg?.takeIf { it.isNotBlank() },
            genres = allGenres,
            originalLanguage = allGenres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            status = when (status) {
                "Đang tiến hành" -> Status.ONGOING
                "Hoàn thành" -> Status.COMPLETED
                else -> Status.UNKNOWN
            },
            stats = SManga.Stats(views = totalView, likes = totalLike, followers = totalFollow),
            extraInfo = listOfNotNull(
                partner?.name?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                publishedDate?.substringBefore('T')?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Ngày phát hành", it) },
            ),
            memo = buildJsonObject {
                put("mangaSlug", "${mangaName.toSlug()}-$mangaId")
            },
        )
    }
}

@Serializable
class PartnerDto(
    val name: String?,
)

@Serializable
class TagDto(
    @SerialName("tag_name") val tagName: String,
)

@Serializable
class ChapterListResponse(
    val data: ChapterListData,
)

@Serializable
class ChapterListData(
    val comics: List<ChapterDto> = emptyList(),
    val totalPage: Int = 1,
)

@Serializable
class ChapterDto(
    val chapterId: Long,
    val chapterTitle: String?,
    val chapterNumber: String?,
    val publishedDate: String?,
    val isVip: Boolean = false,
    @SerialName("unblock_price") val unblockPrice: Long?,
    val totalLike: Long?,
) {
    fun toSChapter(mangaSlug: String, scanlators: List<String>): SChapter {
        val chapterName = chapterNumber?.takeUnless { it.isBlank() }?.let { "Chapter $it" }
            ?: chapterTitle?.takeUnless { it.isBlank() }
            ?: "Chapter $chapterId"
        return SChapter(
            url = chapterId.toString(),
            name = chapterName,
            number = chapterNumber?.toDoubleOrNull() ?: Double.NaN,
            scanlators = scanlators,
            dateUpload = Instant.tryParse(publishedDate),
            stats = SChapter.Stats(likes = totalLike),
            contentAccess = if (isVip || (unblockPrice ?: 0) > 0) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            memo = buildJsonObject {
                put("mangaSlug", mangaSlug)
                chapterNumber?.let { put("num", it) }
            },
        )
    }
}

@Serializable
class ChapterResponse(
    val data: ChapterDataDto,
)

@Serializable
class ChapterDataDto(
    @SerialName("image_urls") val imageUrls: List<String> = emptyList(),
    @SerialName("encrypted_images") val encryptedImages: EncryptedDto?,
)

@Serializable
class EncryptedDto(
    val iv: String,
    @SerialName("encrypted_data") val encryptedData: String,
)

@Serializable
class GenreListResponse(
    val data: List<GenreDto> = emptyList(),
)

@Serializable
class GenreDto(
    val genreId: Long,
    val genreName: String,
)
