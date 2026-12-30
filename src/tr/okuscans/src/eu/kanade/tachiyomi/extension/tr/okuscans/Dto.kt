package eu.kanade.tachiyomi.extension.tr.okuscans

import eu.kanade.tachiyomi.multisrc.duckscans.SeriesDto
import kotlinx.serialization.Serializable

@Serializable
class SeriesPageDto(
    val data: List<SeriesDto>,
    private val pagination: PaginationDto,
) {
    val hasNextPage: Boolean
        get() = pagination.page < pagination.pages
}

@Serializable
class PaginationDto(val page: Int, val pages: Int)
