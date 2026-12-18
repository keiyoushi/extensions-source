package eu.kanade.tachiyomi.extension.fr.hentaiscantrad

import kotlinx.serialization.Serializable

@Serializable
class FallbackRequest(
    val schema: String,
    val chapterId: Long,
    val generation: String,
    val grant: String,
    val reason: String,
)

@Serializable
class FallbackResponse(
    val url: String,
)
