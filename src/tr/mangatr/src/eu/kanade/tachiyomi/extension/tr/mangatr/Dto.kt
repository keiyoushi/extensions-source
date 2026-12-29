package eu.kanade.tachiyomi.extension.tr.mangatr

import keiyoushi.source.model.Page
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.decodeBase64
import java.security.GeneralSecurityException

@Serializable
class ChallengeRequestDto(val challenge: String)

@Serializable
class FramesRequestDto(
    @SerialName("r") private val ref: String,
    @SerialName("t") private val misses: Int,
)

/** The encrypted page list, with the script whose result is part of its key. */
@Serializable
class FramesDto(
    @SerialName("c") val script: String,
    @SerialName("s") private val salt: String,
    @SerialName("d") private val data: String,
) {
    /** The chapter's pages, or null when [answer] doesn't open the list. */
    fun pages(ref: String, answer: String): List<Page>? {
        val key = "$salt:$answer:$ref".sha256()
        val blob = data.decodeBase64()!!.toByteArray()
        val list = try {
            blob.copyOfRange(IV_SIZE, blob.size).aesDecrypt(aesGcm(key, blob.copyOf(IV_SIZE)))
        } catch (_: GeneralSecurityException) {
            return null
        }
        return list.decodeToString().parseAs<PagesDto>().toPages()
    }

    companion object {
        private const val IV_SIZE = 12
    }
}

@Serializable
private class PagesDto(private val pages: List<PageDto>) {
    fun toPages() = pages.map { it.toPage() }.sortedBy { it.index }
}

@Serializable
private class PageDto(
    @SerialName("i") private val index: Int,
    @SerialName("u") private val url: String,
    @SerialName("x") private val key: String,
    @SerialName("n") private val counter: String,
) {
    fun toPage() = Page(index, imageUrl = "$url#$key:$counter")
}
