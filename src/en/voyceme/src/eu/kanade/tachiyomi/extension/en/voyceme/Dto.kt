package eu.kanade.tachiyomi.extension.en.voyceme

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.text.SimpleDateFormat
import java.util.Locale

@Serializable
class VoyceMeComic(
    val author: VoyceMeAuthor? = null,
    val chapters: List<VoyceMeChapter> = emptyList(),
    val description: String? = "",
    val genres: List<VoyceMeGenreAggregation> = emptyList(),
    val id: Int = -1,
    val slug: String = "",
    val status: String? = "",
    val thumbnail: String = "",
    val title: String = "",
) {
    fun toSManga(): SManga = SManga.create().apply {
        title = this@VoyceMeComic.title
        author = this@VoyceMeComic.author?.username.orEmpty()
        description = Parser
            .unescapeEntities(this@VoyceMeComic.description.orEmpty(), true)
            .let { Jsoup.parseBodyFragment(it).text() }
        status = when (this@VoyceMeComic.status.orEmpty()) {
            "completed" -> SManga.Status.COMPLETED
            "ongoing" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
        genre = this@VoyceMeComic.genres.mapNotNull { it.genre?.title }.joinToString(", ")
        url = "/series/$slug"
        thumbnailUrl = VoyceMe.STATIC_URL + thumbnail
    }
}

@Serializable
class VoyceMeAuthor(
    val username: String? = "",
)

@Serializable
class VoyceMeGenreAggregation(
    val genre: VoyceMeGenre? = null,
)

@Serializable
class VoyceMeGenre(
    val title: String? = "",
)

@Serializable
class VoyceMeChapter(
    @SerialName("created_at") val createdAt: String = "",
    val id: Int = -1,
    val images: List<VoyceMePage> = emptyList(),
    val title: String = "",
) {
    fun toSChapter(comicSlug: String): SChapter = SChapter.create().apply {
        name = title
        dateUpload = runCatching { DATE_FORMATTER.parse(createdAt)?.time }
            .getOrNull() ?: 0L
        url = "/series/$comicSlug/$id#comic"
    }

    companion object {
        private val DATE_FORMATTER by lazy { SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH) }
    }
}

@Serializable
class VoyceMePage(
    val image: String = "",
)

@Serializable
class VoyceMeSeriesCollection(
    @SerialName("voyce_series")
    val series: List<VoyceMeComic> = emptyList(),
)

@Serializable
class VoyceChapterImagesCollection(
    @SerialName("voyce_chapter_images")
    val images: List<VoyceMePage> = emptyList(),
)

@Serializable
class PopularQueryVariables(
    val offset: Int,
    val limit: Int,
)

@Serializable
class SearchQueryVariables(
    val offset: Int,
    val limit: Int,
    val searchTerm: String,
)

@Serializable
class DetailsQueryVariables(val slug: String)

@Serializable
class PagesQueryVariables(val chapterId: Int)

typealias LatestQueryVariables = PopularQueryVariables
typealias ChaptersQueryVariables = DetailsQueryVariables
