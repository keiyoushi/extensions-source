package eu.kanade.tachiyomi.extension.es.nartag

import kotlinx.serialization.Serializable

@Serializable
class CutyStartRequest(
    private val chapterId: Int,
)

@Serializable
class CutyStartResponse(
    val hash: String?,
)
