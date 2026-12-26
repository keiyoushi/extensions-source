package eu.kanade.tachiyomi.extension.ar.rocksmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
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
        @SerialName("alternative_titles") private val alternativeTitles: String?,
        private val synopsis: String?,
        @SerialName("cover_url") private val coverUrl: String?,
        private val type: String?,
        private val status: String?,
        @SerialName("is_nsfw") private val isNsfw: Boolean = false,
        @SerialName("release_year") private val releaseYear: Int?,
        @SerialName("view_count") private val viewCount: Long?,
        @SerialName("average_rating") private val averageRating: Double?,
        @SerialName("ratings_count") private val ratingsCount: Int = 0,
        private val authors: List<NameDto> = emptyList(),
        private val artists: List<NameDto> = emptyList(),
        private val genres: List<NameDto> = emptyList(),
        private val slug: String,
    ) {
        fun toSManga(apiUrl: HttpUrl) = SManga(
            url = "/manga/$slug",
            title = title,
            altTitles = altTitles(),
            thumbnailUrl = coverUrl?.let { apiUrl.resolve(it)!!.toString() },
            author = authors.joinToString { it.name }.ifEmpty { null },
            artist = artists.joinToString { it.name }.ifEmpty { null },
            status = when (status) {
                "RELEASING" -> SManga.Status.ONGOING
                "COMPLETED" -> SManga.Status.COMPLETED
                "CANCELED" -> SManga.Status.CANCELLED
                "ON_HOLD" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            contentRating = if (isNsfw) SManga.ContentRating.Adults else null,
            rating = if (ratingsCount > 0) SManga.Rating.of(averageRating, 10, ratingsCount) else null,
            description = MarkdownDescription.Builder().description(synopsis).build(),
            genres = genres.map { it.name },
            extraInfo = listOf(SManga.ExtraInfo("سنة الإصدار", releaseYear?.toString())),
            stats = SManga.Stats(views = viewCount),
        )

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
        private val title: String?,
        @SerialName("created_at") private val createdAt: String?,
    ) {
        fun toSChapter(slug: String) = SChapter(
            url = "/manga/$slug/chapter/$number",
            name = "الفصل $number" + (title?.takeIf { it.isNotBlank() }?.let { " - $it" } ?: ""),
            number = number.toDoubleOrNull() ?: Double.NaN,
            dateUpload = Instant.tryParse(createdAt),
        )
    }
}

@Serializable
class ReaderDto(val chapter: ChapterDto) {
    @Serializable
    class ChapterDto(val pages: List<String>)
}
