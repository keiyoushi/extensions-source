package eu.kanade.tachiyomi.extension.en.asurascans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class DataDto<T>(
    val data: T? = null,
    val meta: MetaDto? = null,
)

@Serializable
class MetaDto(
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
class MangaDto(
    @SerialName("public_url")
    val publicUrl: String,
    val slug: String,
    private val title: String,
    @JsonNames("coverUrl")
    private val cover: String,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        title = this@MangaDto.title
        thumbnailUrl = cover
        url = "/series/$slug" // Keep the old URL structure for compatibility with existing bookmarks
        memo = buildJsonObject {
            put("slug", "$baseUrl$publicUrl".toHttpUrl().pathSegments.last())
        }
    }
}

@Serializable
class MangaDetailsDto(
    private val title: String,
    private val coverUrl: String,
    private val author: String? = null,
    private val artist: String? = null,
    private val description: String? = null,
    private val rating: Double? = null,
    private val bookmarkCount: Int? = null,
    private val type: String? = null,
    private val popularityRank: Int? = null,
    private val alternativeTitles: String? = null,
    private val genres: List<GenreDto>? = null,
    private val status: String? = null,
) {
    fun toSMangaDetails() = SManga.create().apply {
        title = this@MangaDetailsDto.title
        thumbnailUrl = coverUrl
        author = this@MangaDetailsDto.author
        artist = this@MangaDetailsDto.artist
        description = parseDescription()
        genre = buildList {
            type?.replaceFirstChar { it.uppercase() }?.let { add(it) }
            genres?.map { it.name }?.let { addAll(it) }
        }.joinToString()
        status = parseStatus()
        initialized = true
    }

    fun parseDescription(): String = buildString {
        val metadata = listOfNotNull(
            popularityRank?.let { "Rank: #$it" },
            rating?.let { "Rating: %.2f".format(it) },
            bookmarkCount?.let {
                val formatted = when {
                    it >= 1_000_000 -> "%.1fM".format(it / 1_000_000.0)
                    it >= 1_000 -> "%.1fK".format(it / 1_000.0)
                    else -> it.toString()
                }
                "Bookmarks: $formatted"
            },
        )

        if (metadata.isNotEmpty()) {
            append(metadata.joinToString(" • "))
        }

        description
            ?.let { Jsoup.parseBodyFragment(it).text() }
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                if (isNotEmpty()) append("\n\n")
                append(it)
            }

        val cleanAltTitles = alternativeTitles
            ?.let { if (it.contains("•")) it.split("•") else it.split(",") }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }

        if (!cleanAltTitles.isNullOrEmpty()) {
            if (isNotEmpty()) append("\n\n")
            append("Alternative Titles:\n")
            cleanAltTitles.joinTo(this, "\n") { "- $it" }
        }
    }

    fun parseStatus() = when (status?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "hiatus" -> SManga.Status.ON_HIATUS
        "dropped", "axed" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }
}

@Serializable
class MangaUrlDto(
    val publicUrl: String,
    val seriesSlug: String,
) {
    fun apply(manga: SManga, baseUrl: String) = manga.apply {
        url = "/series/$seriesSlug" // Keep the old URL structure for compatibility with existing bookmarks
        memo = buildJsonObject {
            put("slug", "$baseUrl$publicUrl".toHttpUrl().pathSegments.last())
        }
    }
}

@Serializable
class AvailableGenres(
    val availableGenres: List<GenreDto>,
)

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

@Serializable
class Creators(
    val artists: List<String>,
    val authors: List<String>,
)

@Serializable
class FiltersDto(
    val genres: List<GenreDto>,
    val artists: List<String>,
    val authors: List<String>,
)

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>? = null,
)

@Serializable
class ChapterDto(
    private val number: Float,
    private val title: String? = null,
    @SerialName("created_at") private val createdAt: String = "",
    @SerialName("is_premium")
    @JsonNames("is_locked")
    private val isPremium: Boolean = false,
    @SerialName("early_access_until")
    private val earlyAccessUntil: String? = null,
    @SerialName("series_slug") private val seriesSlug: String? = null,
) {
    val isLocked: Boolean
        get() {
            if (isPremium) return true
            val until = earlyAccessUntil ?: return false
            return runCatching {
                Instant.parse(until).toEpochMilliseconds() > System.currentTimeMillis()
            }.getOrDefault(false)
        }

    fun toSChapter(randomMangaSlug: String) = SChapter.create().apply {
        val numberStr = number.toString().removeSuffix(".0")
        url = "/series/$seriesSlug/chapter/$numberStr"
        memo = buildJsonObject {
            put("mangaSlug", randomMangaSlug)
        }
        name = buildString {
            if (isLocked) append("🔒 ")
            append("Chapter $numberStr")
            title?.let { append(" - $it") }
        }

        dateUpload = runCatching {
            Instant.parse(createdAt).toEpochMilliseconds()
        }.getOrDefault(0L)
    }
}

@Serializable
class PremiumPageListDto(
    val data: ChapterWrapper,
) {
    @Serializable
    class ChapterWrapper(
        val chapter: PageListDto,
    )
}

@Serializable
class PageListDto(
    val pages: List<PageDto> = emptyList(),
)

@Serializable
class PageDto(
    val url: String,
    val tiles: List<Int>? = null,
    @SerialName("tile_cols")
    val tileCols: Int? = null,
    @SerialName("tile_rows")
    val tileRows: Int? = null,
)

@Serializable
class RefreshRequestDto(
    @SerialName("refresh_token") val refreshToken: String,
)

@Serializable
class RefreshTokenDto(
    val data: RefreshDataDto,
)

@Serializable
class RefreshDataDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
)

@Serializable
class PageData(
    val tiles: List<Int>,
    val tileCols: Int,
    val tileRows: Int,
)
