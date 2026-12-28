package eu.kanade.tachiyomi.extension.en.allanime

import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesEncrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonString
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

const val BUILD_ID = "194"

const val LANE = "k9"

private const val VERSION: Byte = 1
private const val EPOCH = 5
private const val IV_SIZE = 12
private val laneKey = "e755eae02e4e77f7226874be353d3ff0a177d646bb3a201258fb787dd514b64e".decodeHex()
private val timestampStep = 5.minutes.inWholeMilliseconds

@Serializable
private class Signature(
    @SerialName("v") private val version: Int,
    @SerialName("ts") private val timestamp: Long,
    private val epoch: Int,
    private val buildId: String,
    @SerialName("qh") private val queryHash: String,
    @SerialName("k") private val lane: String,
)

fun signQuery(query: String): String {
    val timestamp = Clock.System.now().toEpochMilliseconds() / timestampStep * timestampStep
    val queryHash = query.sha256().toHexString()
    val iv = "$EPOCH:$BUILD_ID:$queryHash:$timestamp:$LANE".sha256().copyOf(IV_SIZE)
    val signature = Signature(VERSION.toInt(), timestamp, EPOCH, BUILD_ID, queryHash, LANE).toJsonString()

    val encrypted = signature.encodeToByteArray().aesEncrypt(aesGcm(laneKey, iv, encrypt = true))

    return Base64.encode(byteArrayOf(VERSION) + iv + encrypted)
}

fun decryptData(payload: String): String {
    val bytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(payload)
    val iv = bytes.copyOfRange(1, 1 + IV_SIZE)

    return bytes.copyOfRange(1 + IV_SIZE, bytes.size).aesDecrypt(aesGcm(laneKey, iv)).decodeToString()
}
