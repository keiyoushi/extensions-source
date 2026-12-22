package eu.kanade.tachiyomi.extension.id.cosmicscansid

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.time.Instant

@Serializable
class MangaListResponse(
    val data: List<MangaDto>,
    val cursor: CursorDto?,
)

@Serializable
class CursorDto(
    val hasNext: Boolean,
    val nextCursor: String?,
)

@Serializable
class MangaDetailResponse(
    val data: MangaDetailDto,
)

@Serializable
class ReadingPageResponse(
    val data: ReadingPageDto,
)

@Serializable
class MangaDto(
    private val title: String,
    private val slug: String,
    private val cover: String?,
    private val status: String?,
    private val type: String?,
    private val genres: List<String>?,
) {
    fun toSManga(): SManga = SManga(
        url = "/series/$slug",
        title = title,
        thumbnailUrl = cover,
        genres = genres.orEmpty(),
        status = status.toStatus(),
        description = MarkdownDescription.Builder().info(type).build(),
    )
}

@Serializable
class MangaDetailDto(
    private val title: String,
    private val cover: String?,
    private val sinopsis: String?,
    private val type: String?,
    private val author: String?,
    private val artist: String?,
    private val genre: List<String>?,
    private val status: String?,
    private val rating: String?,
    private val published: String?,
    private val serialization: String?,
    val chapters: List<ChapterDto>?,
) {
    fun toSMangaDetails(slug: String): SManga = SManga(
        url = "/series/$slug",
        title = title,
        thumbnailUrl = cover,
        author = author,
        artist = artist,
        status = status.toStatus(),
        genres = genre.orEmpty(),
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        rating = SManga.Rating.of(rating?.toDoubleOrNull(), max = 10),
        description = MarkdownDescription.Builder()
            .info(type, published, serialization)
            .separator()
            .description(sinopsis)
            .build(),
    )
}

private fun String?.toStatus(): SManga.Status = when (this?.lowercase(Locale.ROOT)) {
    "ongoing" -> SManga.Status.ONGOING
    "completed", "complete" -> SManga.Status.COMPLETED
    "hiatus", "on hiatus", "on-hold", "on hold" -> SManga.Status.ON_HIATUS
    "dropped" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}

@Serializable
class ChapterDto(
    private val slug: String,
    private val chapterNum: String,
    private val time: String?,
    @SerialName("redirect_link") val redirectLink: String?,
) {
    fun toSChapter(): SChapter = SChapter(
        url = "/chapter/$slug",
        name = "Chapter $chapterNum",
        dateUpload = Instant.tryParse(time),
    )
}

@Serializable
class ReadingPageDto(
    @SerialName("redirect_link") val redirectLink: String?,
)

@Serializable
class ImageConfigResponse(
    val data: ImageConfig,
)

@Serializable
class ImageConfig(
    val turnstileSiteKey: String,
    val protectionEnabled: Boolean,
)

@Serializable
class ImageSessionRequest(
    @SerialName("turnstile_token") private val turnstileToken: String,
    @SerialName("chapter_slug") private val chapterSlug: String,
    @SerialName("pub") private val publicKey: String,
    @SerialName("dev") private val deviceKey: String,
)

@Serializable
class ImageSessionResponse(
    val data: SealedImageSession,
)

@Serializable
class SealedImageSession(
    val sessionId: String,
    val sealed: SealedKeys,
    @SerialName("v") val version: Int = 1,
)

@Serializable
class SealedKeys(
    @SerialName("pub") val publicKey: String,
    @SerialName("iv") val nonce: String,
    @SerialName("ct") val ciphertext: String,
)
