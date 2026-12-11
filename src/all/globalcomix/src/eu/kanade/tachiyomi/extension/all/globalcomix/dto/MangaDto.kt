package eu.kanade.tachiyomi.extension.all.globalcomix.dto

import eu.kanade.tachiyomi.extension.all.globalcomix.COMIC
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

typealias MangaDto = ResponseDto<MangaDataDto>
typealias MangasDto = PaginatedResponseDto<MangaDataDto>

@Suppress("PropertyName")
@Serializable
@SerialName(COMIC)
class MangaDataDto(
    val name: String,
    val description: String?,
    val status_name: String?,
    val category_name: String?,
    val image_url: String?,
    val artist: ArtistDto,
) : EntityDto() {
    companion object {
        /**
         * Create an [SManga] instance from the JSON DTO element.
         */
        fun MangaDataDto.createManga(): SManga = SManga.create().also {
            it.initialized = true
            it.url = id.toString()
            it.description = description
            it.author = artist.let { it.roman_name ?: it.name }
            it.status = status_name?.let(::convertStatus) ?: SManga.Status.UNKNOWN
            it.genres = listOfNotNull(category_name)
            it.title = name
            it.thumbnailUrl = image_url
        }

        private fun convertStatus(status: String): SManga.Status = when (status) {
            "Ongoing" -> SManga.Status.ONGOING
            "Preview" -> SManga.Status.ONGOING
            "Finished" -> SManga.Status.COMPLETED
            "On hold" -> SManga.Status.ON_HIATUS
            "Cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}
