package eu.kanade.tachiyomi.extension.es.capibaracomics

import kotlinx.serialization.Serializable

@Serializable
class ReaderResponseDto(
    private val data: ReaderDataDto?,
) {
    val html: String get() = data?.html.orEmpty()
}

@Serializable
class ReaderDataDto(
    val html: String = "",
)
