package eu.kanade.tachiyomi.extension.vi.cuutruyenmoe

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
class LivewireComponent(
    val fingerprint: JsonObject,
    val serverMemo: JsonObject,
)

@Serializable
class LivewireMessage(
    val fingerprint: JsonObject,
    val serverMemo: JsonObject,
    val updates: List<LivewireUpdate>,
)

@Serializable
class LivewireUpdate(
    val type: String,
    val payload: JsonElement,
)

@Serializable
class SyncInputPayload(
    val id: String,
    val name: String,
    val value: String,
)

@Serializable
class CallMethodPayload(
    val id: String,
    val method: String,
    val params: List<String>,
)

@Serializable
class GenreOption(
    val name: String,
    val id: String,
)
