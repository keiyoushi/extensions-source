package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Genre(val name: String, val slug: String)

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
