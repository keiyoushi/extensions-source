package eu.kanade.tachiyomi.extension.es.aedex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
class SeriesListDto(
    val data: List<SeriesIdsDto>,
)

@Serializable
class SeriesIdsDto(
    val slug: String,
    val uuid: String,
)

@Serializable
class FreeReaderRequest(
    private val slug: String,
    private val chapter: String,
    private val modo: String,
)

@Serializable
class FreeReaderDto(
    @SerialName("ws_url") val wsUrl: String,
    @SerialName("ws_ticket") val wsTicket: String,
)

@Serializable
class FreeReaderFrameDto(
    val type: String,
    val challenge: String?,
    val code: String?,
    val message: String?,
    @SerialName("redirect_url") val redirectUrl: String?,
    @SerialName("redirect_data") val redirectData: String?,
)

@Serializable
class FreeReaderAckDto(
    private val type: String,
    private val challenge: String,
    private val sig: String,
)

// The reader page's `window.readerContext`
@Serializable
class LectorDto(
    @SerialName("t") val token: String,
    @SerialName("h") val liveKey: String,
    val now: Long,
    val pages: List<String> = emptyList(),
)

@Serializable
class SystemDto(
    @SerialName("cap_sitekey") val capSitekey: String,
    @SerialName("cap_api_endpoint") val capApiEndpoint: String,
)

@Serializable
class CapChallengeResponse(
    val challenge: CapChallenge,
    val token: String,
)

@Serializable
class CapChallenge(
    @SerialName("c") val count: Int,
    @SerialName("s") val saltSize: Int,
    @SerialName("d") val difficulty: Int,
)

@Serializable
class CapRedeemRequest(
    private val token: String,
    private val solutions: List<Int>,
)

@Serializable
class CapRedeemResponse(
    val success: Boolean,
    val token: String?,
)

// The series page's props: the chapters come packed beside the series
@Serializable
class SeriesPageDto(
    val info: JsonObject,
    val packedChapters: String,
)
