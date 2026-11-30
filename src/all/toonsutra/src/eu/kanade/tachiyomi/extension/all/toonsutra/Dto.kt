package eu.kanade.tachiyomi.extension.all.toonsutra

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class DataDto<T>(val data: T)

@Serializable
class GuestDataDto(val tokens: TokensDto)

@Serializable
class TokensDto(
    val accessToken: String,
    val oldApiAccessToken: String,
    val refreshToken: String,
)

@Serializable
class RefreshedTokensDto(
    val accessToken: String,
    val refreshToken: String,
)

@Serializable
class JwtPayloadDto(val exp: Long?)

@Serializable
class GuestRequestDto(@SerialName("device_id") val deviceId: String)

@Serializable
class RefreshRequestDto(@SerialName("refresh_token") val refreshToken: String)

@Serializable
class ListResultDto<T>(val result: ListDto<T>)

@Serializable
class ListDto<T>(
    val count: Int,
    @SerialName("page_count") val pageCount: Int,
    val list: List<T>,
)

@Serializable
class ComicDto(
    @SerialName("comic_id") val id: Int,
    val name: String,
    @SerialName("comic_english_alias") val englishAlias: String?,
    @SerialName("comic_thumbnail") private val thumbnail: String?,
    @SerialName("language_id") val languageId: Int,
    @SerialName("author_name") private val author: String?,
    @SerialName("publisher_name") val publisher: String?,
    @SerialName("comic_genre_name_list") private val genres: String?,
    @SerialName("is_comic_completed") private val completed: Int,
    @SerialName("average_comic_rating") val rating: String?,
    @SerialName("approved_chapter_count") val episodes: Int,
) {
    fun toSManga() = SManga.create().apply {
        url = comicPath(languageId, englishAlias ?: name, id)
        title = name.trim()
        thumbnail_url = thumbnail?.withoutExpiry()
        author = this@ComicDto.author
        genre = this@ComicDto.genres?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.joinToString()
        status = if (completed == 1) SManga.COMPLETED else SManga.UNKNOWN
    }
}

@Serializable
class EditorSectionListDto(val list: List<EditorSectionDto>)

@Serializable
class EditorSectionDto(@SerialName("comic_list") val comics: List<EditorComicDto>)

@Serializable
class EditorComicDto(
    @SerialName("comic_id") val id: Int,
    @SerialName("comic_name") private val name: String,
    @SerialName("comic_english_alias") private val englishAlias: String?,
    @SerialName("comic_thumbnail") private val thumbnail: String?,
    @SerialName("language_id") private val languageId: Int,
) {
    fun toSManga() = SManga.create().apply {
        url = comicPath(languageId, englishAlias ?: name, id)
        title = name.trim()
        thumbnail_url = thumbnail?.withoutExpiry()
    }
}

@Serializable
class UserComicDataDto(
    val description: String?,
    @SerialName("paid_chapter_count") val paidEpisodes: Int,
)

@Serializable
class EditionsDto(val result: List<EditionDto>)

@Serializable
class EditionDto(
    @SerialName("comic_id") val comicId: Int,
    @SerialName("language_id") val languageId: Int,
    @SerialName("language_name") val language: String,
)

@Serializable
class ChapterDto(
    @SerialName("chapter_id") val id: Int,
    val name: String,
    @SerialName("sequence_number") val sequence: Float,
    @SerialName("publish_date") val publishDate: String?,
    val price: Int,
    @SerialName("is_chapter_purchased") val purchased: Int,
) {
    val locked get() = price > 0 && purchased == 0

    fun toSChapter(mangaUrl: String) = SChapter.create().apply {
        url = "$mangaUrl/episode/$id"
        name = if (this@ChapterDto.locked) "🔒 ${this@ChapterDto.name}" else this@ChapterDto.name
        chapter_number = sequence
        date_upload = DATE_FORMAT.tryParseDate(publishDate, SITE_ZONE)
    }
}

@Serializable
class SplitImageListDto(
    val count: Int,
    val list: List<SplitImageDto>,
)

@Serializable
class SplitImageDto(@SerialName("split_img_url") val url: String)

@Serializable
class GenreListDto(val list: List<GenreDto>)

@Serializable
class GenreDto(
    val name: String,
    @SerialName("genre_id") val id: Int,
)

// The site's own path for a comic, with its language codes; it redirects any slug to the canonical one
fun comicPath(languageId: Int, title: String, id: Int): String {
    val code = SITE_LANGUAGES.firstOrNull { it.id == languageId }?.pathCode ?: return "/comic/$id"
    val slug = title.lowercase().replace(SLUG_REGEX, "-").trim('-')
    return "/$code/$slug/$id"
}

// The CDN ignores the expiry; dropping it keeps the cover url stable
private fun String.withoutExpiry() = toHttpUrlOrNull()?.newBuilder()?.removeAllQueryParameters("expires")?.build()?.toString()

class SiteLanguage(val lang: String, val id: Int, val pathCode: String?)

// The site's language ids, and the codes its urls use (none for es and pt: their links are /comic/<id>)
val SITE_LANGUAGES = listOf(
    SiteLanguage("en", 1, "en"),
    SiteLanguage("hi", 2, "hi"),
    SiteLanguage("ta", 3, "ta"),
    SiteLanguage("te", 4, "te"),
    SiteLanguage("id", 5, "id"),
    SiteLanguage("kn", 7, "kn"),
    SiteLanguage("gu", 8, "gu"),
    SiteLanguage("mr", 9, "mr"),
    SiteLanguage("ml", 10, "ml"),
    SiteLanguage("bn", 11, "be"),
    SiteLanguage("es", 12, null),
    SiteLanguage("pt", 13, null),
)

private val SITE_ZONE = ZoneId.of("Asia/Kolkata")

private val SLUG_REGEX = Regex("""[^a-z0-9]+""")

private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
