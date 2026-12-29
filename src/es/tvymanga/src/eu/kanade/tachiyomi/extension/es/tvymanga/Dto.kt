package eu.kanade.tachiyomi.extension.es.tvymanga

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Serializable
class CategoryDto(
    private val id: Int,
    private val name: String,
    private val slug: String,
) {
    fun toSManga(cover: String? = null) = SManga(
        url = slug,
        title = name,
        thumbnailUrl = cover,
        memo = buildJsonObject { put("id", id) },
    )
}

@Serializable
class PostDto(
    private val content: RenderedDto,
    @SerialName("_embedded") private val embedded: EmbeddedDto,
) {
    // A post starts with the hidden cover of its series
    val cover: String? get() = Jsoup.parseBodyFragment(content.rendered).selectFirst("img[width=0]")?.absUrl("src")

    fun toSMangas(): List<SManga> {
        val cover = cover
        return embedded.terms.first().map { it.toSManga(cover) }
    }

    fun toPages(): List<Page> = Jsoup.parseBodyFragment(content.rendered)
        .select("img:not([width=0])")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }
}

@Serializable
class EmbeddedDto(
    @SerialName("wp:term") val terms: List<List<CategoryDto>>,
)

@Serializable
class ChapterDto(
    private val slug: String,
    private val title: RenderedDto,
    @SerialName("date_gmt") private val date: String,
) {
    fun toSChapter(): SChapter {
        val name = Parser.unescapeEntities(title.rendered, false)
        return SChapter(
            url = slug,
            name = name,
            number = CHAPTER_NUMBER.findAll(name).lastOrNull()?.let { match ->
                val (number, part) = match.destructured
                if (part.isEmpty()) number.toDouble() else "$number.$part".toDouble()
            },
            dateUpload = Instant.tryParse("${date}Z"),
        )
    }

    companion object {
        // The last number, with its part in "Blue Lock 370 Parte 2", but not that of "Los 4 Caballeros del Apocalipsis" or "Kaiju No. 8"
        private val CHAPTER_NUMBER = Regex(
            """(?<![\w.]|parte |No\. )(\d+(?:\.\d+)?)(?: parte (\d+))?(?=$| ?[^\w\s]| (?:en )?español)""",
            RegexOption.IGNORE_CASE,
        )
    }
}

@Serializable
class RenderedDto(
    val rendered: String,
)
