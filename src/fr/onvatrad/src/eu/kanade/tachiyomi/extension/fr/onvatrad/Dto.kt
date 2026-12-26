package eu.kanade.tachiyomi.extension.fr.onvatrad

import keiyoushi.source.model.SManga
import keiyoushi.zip.dataRange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup

@Serializable
class PostDto(
    private val id: Int,
    private val categories: List<Int>,
    private val tags: List<Int>,
    private val title: RenderedDto,
    val content: RenderedDto,
    @SerialName("_embedded") private val embedded: EmbeddedDto?,
) {
    private val thumbnailUrl: String?
        get() = embedded?.media?.firstNotNullOfOrNull { it.sourceUrl }

    // Tag names come with ?_embed (wp:term holds categories then tags); categories are sections, not genres
    private val genres: List<String>
        get() = embedded?.terms.orEmpty().flatten()
            .filter { it.taxonomy == "post_tag" }
            .map { it.name }

    val isAllowed: Boolean
        get() = categories.any { it == 4 || it == 13 } && tags.none { it in EXCLUDED_TAGS }

    // 10 and 11 are the only sections that carry a status; a (fin) marker in the body is read on the detail
    val baseStatus: SManga.Status
        get() = when {
            10 in categories -> SManga.Status.ONGOING
            11 in categories -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }

    fun toSManga() = SManga(
        url = id.toString(),
        title = cleanTitle(title.rendered),
        thumbnailUrl = thumbnailUrl,
        status = baseStatus,
        genres = genres,
    )
}

@Serializable
class RenderedDto(val rendered: String)

@Serializable
class EmbeddedDto(
    @SerialName("wp:featuredmedia") val media: List<MediaDto> = emptyList(),
    @SerialName("wp:term") val terms: List<List<TermDto>> = emptyList(),
)

@Serializable
class MediaDto(
    @SerialName("source_url") val sourceUrl: String?,
)

@Serializable
class TermDto(
    val name: String = "",
    val taxonomy: String = "",
)

// Image page inside a ZIP, carried in the page URL's fragment for ZipInterceptor
@Serializable
class ZipImage(
    val name: String,
    private val offset: Long,
    val compressedSize: Long,
    val method: Int,
    private val localHeaderAllowance: Int,
) {
    fun dataRange() = dataRange(offset, compressedSize, localHeaderAllowance)
}

// Site tags whose series are left out
val EXCLUDED_TAGS = listOf(153, 110, 109, 154, 2564, 95, 1604, 612, 1558, 863)

private val TITLE_WHITESPACE = Regex("""\s+""")
private val SPACE_BEFORE_PAREN = Regex("""\s+\)""")
private val MULTI_SPACE = Regex("""\s{2,}""")

// Titles carry site noise after the work's name (section, format, "tous les épisodes", shortener words...)
private const val NOISE_GAP = """[\s,|/\u2013-]"""
private const val NOISE_WORD =
    """(?:scans?|(?:web)?toons?|manhwas?|mangas?|hentai|mature|bd|livre|pdf|vf|fr|gratuits?|en|le|tous les (?:épisodes|chapitres)|(?:épisode|episode|ep|chapitres?|scan) \d+(?:-\d+)?(?: ?\(?et ?(?:\+|plus)?\)?)?|🔞)(?![\p{L}\p{N}])"""
private val TITLE_NOISE = Regex(
    """(?:$NOISE_GAP+$NOISE_WORD|$NOISE_GAP*\($NOISE_WORD(?:$NOISE_GAP+$NOISE_WORD)*\s*\))+(?=\s*(?:[()/\u2013]|${'$'}))""",
    RegexOption.IGNORE_CASE,
)

private fun cleanTitle(raw: String): String {
    val decoded = Jsoup.parseBodyFragment(raw).wholeText().replace(TITLE_WHITESPACE, " ").trim()
    val cleaned = decoded.replace(TITLE_NOISE, "")
        .replace(SPACE_BEFORE_PAREN, ")")
        .replace(MULTI_SPACE, " ")
        .trim()
    return cleaned.ifBlank { decoded }
}
