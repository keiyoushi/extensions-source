package eu.kanade.tachiyomi.extension.vi.lxhentai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
internal class TurnstilePayload(
    @SerialName("cf-turnstile-response")
    val turnstileResponse: String,
)

@Serializable
internal class TokenResponse(
    @SerialName("is_bot")
    val isBot: Boolean = true,
    @SerialName("action_token")
    val actionToken: String?,
    val e: String?,
)

@Serializable
internal class EncryptedToken(
    val at: String?,
)

@Serializable
internal class LivewireInitialData(
    val fingerprint: JsonObject,
    val serverMemo: JsonObject,
)

@Serializable
internal class LivewireMessage(
    val fingerprint: JsonObject,
    val serverMemo: JsonObject,
    val updates: List<LivewireUpdate>,
)

@Serializable
internal class LivewireUpdate(
    val type: String,
    val payload: LivewireUpdatePayload,
)

@Serializable
internal class LivewireUpdatePayload(
    val id: String,
    val event: String,
    val params: List<JsonElement>,
)

@Serializable
internal class LivewireResponse(
    val effects: LivewireEffects?,
    val serverMemo: JsonObject?,
)

@Serializable
internal class LivewireEffects(
    val dispatches: List<LivewireDispatch> = emptyList(),
)

@Serializable
internal class LivewireDispatch(
    val event: String?,
    val data: LivewireDispatchData?,
)

@Serializable
internal class LivewireDispatchData(
    val data: String?,
    val flags: List<Int>?,
)

@Serializable
internal class WebViewerDto(
    val m: String?,
    val t: String?,
    val u: String?,
    val k: String?,
    val a: Int?,
    val b: Int?,
    val c: Int?,
    val d: Int?,
    val f: Int?,
)

@Serializable
internal class ImageManifest(
    val u: List<String> = emptyList(),
    val f: List<Int>?,
    val k: Int?,
    val n: String?,
    val m: Int?,
)
