package eu.kanade.tachiyomi.extension.vi.mimihentai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
class LivewireComponent(
    val fingerprint: JsonElement,
    val serverMemo: JsonElement,
)

@Serializable
class LivewireUpdate(
    private val fingerprint: JsonElement,
    private val serverMemo: JsonElement,
    private val updates: List<LivewireAction>,
)

@Serializable
class LivewireAction(
    private val type: String,
    private val payload: JsonElement,
)

@Serializable
class SyncInput(
    private val id: String,
    private val name: String,
    private val value: String,
)

@Serializable
class CallMethod(
    private val id: String,
    private val method: String,
    private val params: List<String>,
)
