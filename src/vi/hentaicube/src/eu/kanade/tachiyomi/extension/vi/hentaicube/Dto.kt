package eu.kanade.tachiyomi.extension.vi.hentaicube

import kotlinx.serialization.Serializable

@Serializable
class PagesRequest(
    private val manga: Int,
    private val chapter: Int,
)

@Serializable
class PagesResponse(
    val items: List<String>,
)

@Serializable
class VerifyRequest(
    private val token: String,
)
