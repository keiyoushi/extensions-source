package eu.kanade.tachiyomi.extension.vi.yuriland

import kotlinx.serialization.Serializable

@Serializable
class ChapterImagesResponse(
    val html: String?,
)

@Serializable
class FilterData(
    val selectFields: List<SelectField>,
    val genreLabel: String,
    val genreHint: String,
    val genres: List<GenreOption>,
)

@Serializable
class SelectField(
    val param: String,
    val label: String,
    val options: List<SelectOption>,
)

@Serializable
class SelectOption(
    val name: String,
    val value: String,
)

@Serializable
class GenreOption(
    val name: String,
    val id: Int,
)
