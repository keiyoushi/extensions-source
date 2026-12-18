package eu.kanade.tachiyomi.extension.pt.mangadash

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class MangaListDto(
    val items: List<MangaItemDto>,
    private val pagination: PaginationDto,
) {
    val hasNext get() = pagination.hasNext
}

@Serializable
class MangaItemDto(
    private val id: Int,
    private val slug: String,
    private val nome: String,
    private val capa: String,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$id-$slug",
        title = nome,
        thumbnailUrl = "$baseUrl/static/covers/".toHttpUrl().resolve(capa)?.toString(),
    )
}

@Serializable
class PaginationDto(
    @SerialName("has_next") val hasNext: Boolean,
)

@Serializable
class ChapterDataDto(
    val pdfUrl: String?,
    val pdfUrlFallback: String?,
    val capituloId: Int,
    val isUserLoggedIn: Boolean,
)

@Serializable
class FilterDataDto(
    val categories: List<FilterOptionDto>,
    val years: List<FilterOptionDto>,
)

@Serializable
class FilterOptionDto(
    val name: String,
    val value: String,
)
