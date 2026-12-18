package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Genre(val name: String, val slug: String)

/** The library's form token, checksum factors and cookie, from its cards container. */
@Serializable
class LibraryConfig(
    @SerialName("f0") val tokenName: String,
    @SerialName("f1") val tokenValue: String,
    @SerialName("f2") val checksumName: String,
    @SerialName("n3") val pageFactor: Int,
    @SerialName("n4") val searchFactor: Int,
    @SerialName("n5") val statusFactor: Int,
    @SerialName("n6") val genreFactor: Int,
    @SerialName("n7") val checksumBase: Int,
    @SerialName("c8") val cookieName: String,
    @SerialName("c9") val cookieValue: String,
)

@Serializable
class LibraryResponse(val success: Boolean, val data: LibraryResult?)

@Serializable
class LibraryResult(
    val html: String,
    @SerialName("current_page") val currentPage: Int,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class GateRequest(val ts: String)

@Serializable
class GateResponse(val ok: Boolean)

/** What a chapter's image requests need: the reader's Turnstile sitekey and image request headers. */
@Serializable
class ReaderImages(val siteKey: String, val headers: Map<String, String>)
