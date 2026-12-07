package eu.kanade.tachiyomi.extension.ar.rocksmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class GenresDto(val genres: List<GenreDto>) {
    @Serializable
    class GenreDto(val name: String, val slug: String)
}

@Serializable
class DetailsDto(val manga: MangaDto) {
    @Serializable
    class MangaDto(
        private val title: String,
        @SerialName("alternative_titles") private val alternativeTitles: String? = null,
        private val synopsis: String? = null,
        @SerialName("cover_url") private val coverUrl: String? = null,
        private val status: String? = null,
        private val authors: List<NameDto> = emptyList(),
        private val artists: List<NameDto> = emptyList(),
        private val genres: List<NameDto> = emptyList(),
        private val slug: String,
    ) {
        fun toSManga(apiUrl: String) = SManga.create().apply {
            url = "/manga/$slug"
            title = this@MangaDto.title
            author = authors.joinToString { it.name }.ifEmpty { null }
            artist = artists.joinToString { it.name }.ifEmpty { null }
            description = buildString {
                synopsis?.let { append(it) }
                altTitles().takeIf { it.isNotEmpty() }?.let {
                    if (isNotEmpty()) append("\n\n")
                    append("أسماء أخرى:\n", it.joinToString("\n"))
                }
            }.ifEmpty { null }
            genre = this@MangaDto.genres.joinToString { it.name }.ifEmpty { null }
            thumbnailUrl = coverUrl?.let { "$apiUrl$it" }
            status = when (this@MangaDto.status) {
                "RELEASING" -> SManga.Status.ONGOING
                "COMPLETED" -> SManga.Status.COMPLETED
                "CANCELED" -> SManga.Status.CANCELLED
                "ON_HOLD" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            }
        }

        // Some entries hold a JSON array of {lang, title} in this string instead of plain text
        private fun altTitles(): List<String> {
            val titles = alternativeTitles?.takeIf { it.isNotBlank() } ?: return emptyList()
            return if (titles.startsWith("[")) titles.parseAs<List<AltTitleDto>>().map { it.title } else listOf(titles)
        }
    }

    @Serializable
    class NameDto(val name: String)

    @Serializable
    class AltTitleDto(val title: String)
}

@Serializable
class ChapterListDto(val mangaSlug: String, val chapters: List<ChapterDto>) {
    @Serializable
    class ChapterDto(
        val id: Int,
        private val number: String,
        private val title: String? = null,
        @SerialName("created_at") private val createdAt: String? = null,
    ) {
        fun toSChapter(slug: String) = SChapter.create().apply {
            url = "/manga/$slug/chapter/${this@ChapterDto.number}"
            name = "الفصل ${this@ChapterDto.number}" + (title?.takeIf { it.isNotBlank() }?.let { " - $it" } ?: "")
            chapterNumber = this@ChapterDto.number.toFloatOrNull() ?: -1f
            dateUpload = Instant.tryParse(createdAt)
        }
    }
}

@Serializable
class ReaderDto(val chapter: ChapterDto) {
    @Serializable
    class ChapterDto(val pages: List<String>)
}
