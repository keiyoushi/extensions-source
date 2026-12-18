package eu.kanade.tachiyomi.extension.th.mangablackcat

import kotlinx.serialization.Serializable

@Serializable
class ComicSeriesDto(
    val author: AuthorDto?,
) {
    @Serializable
    class AuthorDto(val name: String)
}

@Serializable
class RatingSnapshotDto(
    val data: RatingDataDto,
) {
    @Serializable
    class RatingDataDto(
        val average: Double,
        val count: Int,
    )
}

@Serializable
class GenreDto(
    val id: String,
    val name: String,
)
