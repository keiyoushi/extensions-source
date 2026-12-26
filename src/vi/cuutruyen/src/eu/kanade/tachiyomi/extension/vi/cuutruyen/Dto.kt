package eu.kanade.tachiyomi.extension.vi.cuutruyen

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class MangaListResponse(
    val data: List<MangaListItem>,
    @SerialName("_metadata") val metadata: PaginationMetadata,
)

@Serializable
class PaginationMetadata(
    @SerialName("current_page") val currentPage: Int,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class MangaListItem(
    private val id: Int,
    private val name: String,
    @SerialName("cover_url") private val coverUrl: String,
    @SerialName("cover_mobile_url") private val coverMobileUrl: String?,
) {
    fun toSManga(useMobileCover: Boolean): SManga = SManga(
        url = id.toString(),
        title = name,
        thumbnailUrl = (if (useMobileCover) coverMobileUrl ?: coverUrl else coverUrl).normalizeStorageUrl(),
    )
}

@Serializable
class MangaDetailResponse(val data: MangaDetailDto)

@Serializable
class MangaDetailDto(
    private val id: Int,
    private val name: String,
    @SerialName("cover_url") private val coverUrl: String,
    @SerialName("cover_mobile_url") private val coverMobileUrl: String?,
    @SerialName("panorama_url") private val panoramaUrl: String?,
    @SerialName("panorama_mobile_url") private val panoramaMobileUrl: String?,
    private val author: AuthorDto?,
    @SerialName("full_description") private val fullDescription: String?,
    private val tags: List<MangaTagDto>,
    private val titles: List<TitleDto> = emptyList(),
    @SerialName("official_url") private val officialUrl: String?,
    @SerialName("views_count") private val viewsCount: Long?,
    @SerialName("is_nsfw") private val isNsfw: Boolean = false,
    private val team: TeamDto?,
) {
    fun teamNames(): List<String> = listOfNotNull(team?.name?.takeIf { it.isNotBlank() })

    fun toSManga(useMobileCover: Boolean): SManga = SManga(
        url = id.toString(),
        title = name,
        altTitles = titles.map { it.name }
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(name.trim(), ignoreCase = true) }
            .distinct(),
        thumbnailUrl = (if (useMobileCover) coverMobileUrl ?: coverUrl else coverUrl).normalizeStorageUrl(),
        banner = (if (useMobileCover) panoramaMobileUrl ?: panoramaUrl else panoramaUrl)
            ?.takeIf { it.isNotBlank() }
            ?.normalizeStorageUrl(),
        author = author?.name,
        genres = tags.map { it.name },
        originalLanguage = tags.firstNotNullOfOrNull { comicTypeLanguage(it.slug) },
        contentRating = if (isNsfw || tags.any { it.slug == "nsfw" }) SManga.ContentRating.Adults else null,
        description = fullDescription.toMarkdownDescription(),
        status = tags.toStatus(),
        stats = SManga.Stats(views = viewsCount),
        externalLinks = listOfNotNull(
            officialUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?.let { SManga.ExternalLink("Official", it) },
        ),
        extraInfo = listOfNotNull(
            team?.name?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
        ),
    )

    private fun List<MangaTagDto>.toStatus(): SManga.Status {
        val slugs = map { it.slug }
        return when {
            "tam-ngung" in slugs -> SManga.Status.ON_HIATUS
            "da-hoan-thanh" in slugs || "oneshot" in slugs -> SManga.Status.COMPLETED
            "dang-tien-hanh" in slugs -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class TitleDto(val name: String)

@Serializable
class TeamDto(val name: String)

@Serializable
class AuthorDto(val name: String)

@Serializable
class MangaTagDto(val name: String, val slug: String)

@Serializable
class ChapterListResponse(val data: List<ChapterDto>)

@Serializable
class ChapterDto(
    private val id: Int,
    private val number: String,
    private val name: String?,
    @SerialName("created_at") private val createdAt: String?,
    private val order: Int?,
    @SerialName("views_count") private val viewsCount: Long?,
) {
    private val sortOrder: Int get() = order ?: id

    fun toSChapter(mangaId: String, scanlators: List<String>): SChapter {
        val chapterName = buildString {
            append("Chương ")
            append(this@ChapterDto.number)
            this@ChapterDto.name?.takeIf { it.isNotEmpty() }?.let {
                append(' ')
                append(it)
            }
        }
        return SChapter(
            url = id.toString(),
            name = chapterName,
            number = this@ChapterDto.number.toDoubleOrNull() ?: Double.NaN,
            scanlators = scanlators,
            dateUpload = Instant.tryParse(createdAt),
            stats = SChapter.Stats(views = viewsCount),
            memo = buildJsonObject { put("mangaId", JsonPrimitive(mangaId)) },
        )
    }

    companion object {
        fun sortDescending(chapters: List<ChapterDto>): List<ChapterDto> = chapters.sortedByDescending { it.sortOrder }
    }
}

@Serializable
class ChapterReaderResponse(val data: ChapterReaderDto)

@Serializable
class ChapterReaderDto(val pages: List<ChapterPageDto>)

@Serializable
class ChapterPageDto(
    val order: Int,
    @SerialName("image_url") private val imageUrl: String,
    @SerialName("drm_data") private val drmData: String?,
) {
    fun imageUrlWithDrm(): String = imageUrl.normalizeStorageUrl().toHttpUrl().newBuilder()
        .apply {
            drmData?.takeIf(String::isNotBlank)?.let {
                fragment("drm_data=$it")
            }
        }
        .build()
        .toString()
}

@Serializable
class TagResponse(val data: TagGroupsDto)

@Serializable
class TagGroupsDto(
    @SerialName("common_tags") private val commonTags: List<TagDto>,
    @SerialName("warning_tags") private val warningTags: List<TagDto>,
    @SerialName("normal_tags") private val normalTags: List<TagDto>,
) {
    fun allTags(): List<TagOption> = (commonTags + warningTags + normalTags)
        .distinctBy { it.slug }
        .map { TagOption(it.name, it.slug) }
}

@Serializable
class TagDto(
    val id: Int,
    val name: String,
    val slug: String,
)

internal fun String?.toMarkdownDescription(): String? = this
    ?.takeIf { it.isNotBlank() }
    ?.let { Jsoup.parseBodyFragment(it).body().toMarkdown() }
    ?.takeIf { it.isNotBlank() }

// Website redirect there domain cdn in javascript
private fun String.normalizeStorageUrl(): String {
    val url = toHttpUrl()
    val replacementHost = when (url.host) {
        "storage-ct.lrclib.net" -> "storage-bravo.cuutruyen.net"
        "storage-ct-riften.site" -> "storage-charlie.cuutruyen.net"
        else -> return this
    }

    return url.newBuilder()
        .host(replacementHost)
        .build()
        .toString()
}
