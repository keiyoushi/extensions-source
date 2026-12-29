package eu.kanade.tachiyomi.multisrc.initmanga

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

@Serializable
class SearchDto(
    private val title: String,
    private val url: String,
    private val thumb: String?,
    @SerialName("post_type") val postType: String,
) {
    fun toSManga() = SManga(
        url = url.toHttpUrl().encodedPath,
        title = Jsoup.parseBodyFragment(title).body().text(),
        thumbnailUrl = thumb,
    )
}

@Serializable
class EncryptedPayloadDto(
    val ciphertext: String,
    @SerialName("iv") val initVector: String,
    val salt: String?,
    @SerialName("cid") val chapterId: Long?,
    @SerialName("e") val epoch: Long?,
    @SerialName("g") val grant: String?,
)

@Serializable
class InitMangaDataDto(
    @SerialName("decryption_key") val decryptionKey: String,
    val nonce: String?,
)

@Serializable
class ChapterKeyRequestDto(
    @SerialName("chapter_id") private val chapterId: Long,
    private val epoch: Long,
    private val grant: String,
    private val verdict: String,
    private val score: Int,
    private val codes: List<String>,
    @SerialName("challenge_token") private val challengeToken: String,
)

@Serializable
class ChapterKeyResponseDto(
    val key: String?,
    val code: String?,
    val data: ChapterKeyErrorDataDto?,
)

@Serializable
class ChapterKeyErrorDataDto(
    val token: String?,
)

@Serializable
class ChapterListDto(
    val items: List<ChapterDto>,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class ChapterDto(
    val title: String?,
    val number: Double,
    val slug: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("lock_type") val lockType: String,
    @SerialName("is_purchased") val isPurchased: Boolean,
)

@Serializable
class GenreData(
    val name: String,
    val path: String,
)

@Serializable
class ImageVaultDto(
    val url: String,
    val nonce: String,
    val tok: String,
)

@Serializable
class ImageKeyResponseDto(
    val data: ImageKeyDto,
)

@Serializable
class ImageKeyDto(
    @SerialName("k") val maskedKey: String,
    @SerialName("s") val salt: String?,
    @SerialName("u") val maskedUrls: String,
)
