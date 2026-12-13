package eu.kanade.tachiyomi.extension.es.mangasnosekai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ChapterWrapper(
    @SerialName("chapters_to_display") val chapters: List<Chapter>,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class Chapter(
    val name: String,
    @SerialName("name_extend") val nameExtend: String,
    val number: String,
    @SerialName("link") val url: String,
    val date: String,
)

@Serializable
class JsonLd(
    @SerialName("@type") val type: String?,
    val name: String?,
)
