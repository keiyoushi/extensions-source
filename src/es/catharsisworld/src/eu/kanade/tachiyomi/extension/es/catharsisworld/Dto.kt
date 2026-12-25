package eu.kanade.tachiyomi.extension.es.catharsisworld

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

// The chapter loader's encrypted field
@Serializable
class ReaderDataDto(
    @SerialName("p") val pageTokens: List<String>,
    @SerialName("r") val heartbeat: String,
    @SerialName("n") val siteTime: Long?,
)

@Serializable
class TurnstileSystemDto(
    @SerialName("turnstile_sitekey") val turnstileSitekey: String,
)

@Serializable
class SyncSessionRequest(
    @SerialName("cid") private val chapterId: Long,
    @SerialName("t") private val time: Long,
    @SerialName("v") private val version: Int,
)

// What the site's reader reports every 20 s while a chapter is open
@Serializable
class PresenceRequest(
    private val path: String,
    private val title: String,
    private val device: String,
    private val guestId: String,
    private val totalPages: Int?,
    private val mangaTitle: String?,
    private val chapterNum: JsonPrimitive?,
)
