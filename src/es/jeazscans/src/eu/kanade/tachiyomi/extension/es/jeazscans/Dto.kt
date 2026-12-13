package eu.kanade.tachiyomi.extension.es.jeazscans

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ReaderTicket(
    val chapter: Int,
    val nonce: String,
    val bits: Int,
    val url: String,
)

@Serializable
class TicketRequest(
    private val chapter: Int,
    private val nonce: String,
    private val counter: String,
)

@Serializable
class TicketResponse(
    val pages: List<TicketPage>,
)

@Serializable
class TicketPage(
    val index: Int,
    val url: String,
)

@Serializable
class ChaptersResponse(
    val chapters: List<ChapterItem>,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
class ChapterItem(
    val number: String,
    val title: String,
    @SerialName("published_at") val publishedAt: String?,
    @SerialName("is_locked") val isLocked: Boolean,
)
