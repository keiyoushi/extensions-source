package eu.kanade.tachiyomi.extension.en.mangamo

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import java.net.URLEncoder

@Serializable
class SeriesDto(
    val id: Int,
    private val name: String,
    @SerialName("name_lowercase") private val nameLowercase: String,
    private val description: String?,
    private val authors: List<NamedDto>?,
    private val genres: List<NamedDto>?,
    private val ongoing: Boolean?,
    private val releaseStatusTag: String?,
    private val titleArt: String?,
    val enabled: Boolean?,
    val onlyOnMangamo: Boolean?,
    val onlyTransactional: Boolean?,
) {
    // Stored urls keep the form encoding of the slug
    val url get() = "/catalog/${URLEncoder.encode(nameLowercase.replace(' ', '-'), Charsets.UTF_8.name())}?$SERIES_QUERY_PARAM=$id"

    fun toSManga() = SManga.create().apply {
        url = this@SeriesDto.url
        title = name
        author = authors?.joinToString { it.name }
        description = MarkdownDescription.Builder()
            .description(this@SeriesDto.description)
            .build()
        genres = this@SeriesDto.genres?.map { it.name }.orEmpty()
        status = when (releaseStatusTag) {
            "Ongoing" -> SManga.Status.ONGOING
            "series-complete", "Completed" -> SManga.Status.COMPLETED
            "Paused" -> SManga.Status.ON_HIATUS
            else -> if (ongoing == true) SManga.Status.ONGOING else SManga.Status.UNKNOWN
        }
        thumbnailUrl = titleArt
        initialized = true
    }
}

@Serializable
class NamedDto(val name: String)

@Serializable
class SeriesAccessDto(
    val maxFreeChapterNumber: Double?,
    // A number, or "NaN"
    private val maxMeteredReadingChapterNumber: JsonPrimitive?,
    val onlyTransactional: Boolean?,
) {
    val maxMeteredChapterNumber get() = maxMeteredReadingChapterNumber?.floatOrNull
}

@Serializable
class ChapterDto(
    private val id: Int,
    private val seriesId: Int,
    val chapterNumber: Float?,
    private val name: String?,
    private val createdAt: Long?,
    val enabled: Boolean?,
    val alwaysFree: Boolean?,
    val onlyTransactional: Boolean?,
    private val type: String?,
) {
    val isVolume get() = type == "volume"

    fun toSChapter(chapterNumber: Float, suffix: String): SChapter? {
        val name = name ?: return null
        return SChapter.create().apply {
            url = "?$SERIES_QUERY_PARAM=$seriesId&$CHAPTER_QUERY_PARAM=$id"
            this.name = name + suffix
            this.chapterNumber = chapterNumber
            createdAt?.let { dateUpload = it }
        }
    }
}

@Serializable
class UserDto(val isSubscribed: Boolean?)

@Serializable
class PageDto(val pageNumber: Int, val uri: String)

@Serializable
class PageRequestDto(private val idToken: String)

@Serializable
class LoginRequestDto(private val purchaserInfo: PurchaserInfoDto)

@Serializable
class PurchaserInfoDto(private val originalAppUserId: String)

@Serializable
class LoginDto(val accessToken: String)

@Serializable
class SignUpRequestDto(private val returnSecureToken: Boolean)

@Serializable
class SignUpDto(val localId: String)

@Serializable
class CustomTokenRequestDto(private val token: String, private val returnSecureToken: Boolean)

@Serializable
class TokenDto(val idToken: String, val refreshToken: String, val expiresIn: Long)

@Serializable
class RefreshedTokenDto(
    @SerialName("id_token") val idToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Long,
)
