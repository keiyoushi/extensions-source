package eu.kanade.tachiyomi.extension.es.shonensemanal

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Document

@Serializable
class MangaDto(
    val slug: String,
    val name: String,
    val description: String?,
    val year: String,
    val author: String,
    @SerialName("card_image")
    val cardImage: String,
    @SerialName("genre_name")
    val genreName: String,
    val tags: List<String>,
)

// The reader's #chapter-reader[data-chapter]
@Serializable
class ReaderChapterDto(
    val osts: List<OstDto>,
    val ostTransitions: List<OstTransitionDto>,
)

@Serializable
class OstDto(
    val id: Int,
    val src: String,
)

// Plays track [to] from position page + progress up to, not including, pageEnd + progressEnd (1-based)
@Serializable
class OstTransitionDto(
    val page: Int,
    val progress: Double,
    val pageEnd: Int?,
    val progressEnd: Double?,
    val to: Int,
)

private val catalogMarker = Regex("""mangaDataJson\s*=\s*"""")

internal fun Document.extractCatalog(): List<MangaDto> {
    val script = selectFirst("script:containsData(mangaDataJson)")!!.data()
    val start = script.indexOf('"', catalogMarker.find(script)!!.range.last) + 1
    val end = script.indexOf("]\";", start)
    return "\"${script.substring(start, end)}]\"".parseAs<String>().parseAs()
}

fun MangaDto.toSManga() = SManga(
    url = "/manga/$slug",
    title = name,
    thumbnailUrl = cardImage,
    author = author.takeIf(String::isNotEmpty),
    genres = (listOf(genreName) + tags).filter(String::isNotEmpty),
    description = MarkdownDescription.Builder()
        .info(year)
        .description(description)
        .build(),
    initialized = true,
)

// The track url the reader plays at the top of each page, or null
fun ReaderChapterDto.trackPerPage(pageCount: Int): List<String?> {
    val sources = osts.associate { it.id to it.src }
    return (1..pageCount).map { page ->
        ostTransitions.firstOrNull {
            page >= it.page + it.progress && (it.pageEnd == null || page < it.pageEnd + (it.progressEnd ?: 0.0))
        }?.let { sources[it.to] }
    }
}
