package eu.kanade.tachiyomi.extension.en.getcomics

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
class RenderedDto(val rendered: String)

@Serializable
class TagDto(
    val id: Int,
    private val name: String,
    private val slug: String,
    val count: Int,
) {
    val isSeries get() = count > 1 && id !in NOT_SERIES

    fun toSManga(posts: List<PostDto>) = SManga(
        url = TAG_PREFIX + slug,
        title = name.unescape(),
        // A tag has neither of its own
        thumbnailUrl = posts.firstNotNullOfOrNull { it.cover },
        genres = posts.firstOrNull()?.genres.orEmpty(),
        readingMode = SManga.ReadingMode.LeftToRight,
    )
}

@Serializable
class EmbeddedDto(@SerialName("wp:term") val terms: List<List<TermDto>>)

@Serializable
class TermDto(val name: String)

@Serializable
class PostDto(
    private val id: Int,
    private val title: RenderedDto,
    val tags: List<Int>,
    @SerialName("date_gmt") private val date: String?,
    private val content: RenderedDto?,
    @SerialName("jetpack_featured_media_url") private val featuredMedia: String,
    @SerialName("_embedded") private val embedded: EmbeddedDto?,
) {
    // Without the query that scales it down
    val cover get() = featuredMedia.substringBefore('?').ifEmpty { null }

    private val name get() = title.rendered.unescape()

    val genres get() = embedded?.terms.orEmpty().flatten().map { it.name.unescape() }.distinct()

    private fun document(): Document = Jsoup.parseBodyFragment(content!!.rendered)

    fun toSManga() = SManga(url = id.toString(), title = name, thumbnailUrl = cover)

    fun toSMangaDetails(): SManga {
        val document = document()
        val story = document.selectFirst("h2")?.nextElementSiblings()?.takeWhile { it.normalName() != "h2" }?.filter { it.normalName() == "p" }
        return toSManga().apply {
            description = MarkdownDescription.Builder().apply { story?.forEach { description(it) } }.build()
            genres = this@PostDto.genres
            extraInfo = listOf(SManga.ExtraInfo("Year", document.year()))
            status = SManga.Status.COMPLETED
            readingMode = SManga.ReadingMode.LeftToRight
        }
    }

    private fun Document.year() = (selectFirst("p > strong:contains(Year :)")?.nextSibling() as? TextNode)?.text()?.substringBefore('|')?.trim()

    /** Each file as a chapter, of this post or of a [tag] it has. */
    fun toSChapters(tag: Boolean = false): List<SChapter> {
        val downloads = downloads()
        return downloads.mapIndexed { index, download ->
            val title = if (downloads.size == 1) name else download.name
            SChapter(
                url = "$id/$index",
                // The app takes the title of the entry off the name, which would leave nothing of a post's own
                name = if (downloads.size == 1 && !tag) "Chapter" else title,
                // Years and volumes in the names would be taken for the number
                number = ISSUE_REGEX.find(title)?.groupValues?.get(1)?.toDouble(),
                dateUpload = DateTimeFormatter.ISO_LOCAL_DATE_TIME.tryParseDateTime(date, ZoneOffset.UTC),
                thumbnail = cover?.takeIf { tag }?.let(SChapter::Thumbnail),
            )
        }.asReversed()
    }

    fun downloads() = downloads(document())

    // Each file has an info paragraph or a list item, with its links in or after it
    private fun downloads(document: Document): List<Download> {
        val sections = mutableListOf<Pair<String, MutableMap<String, String>>>()
        document.select("p:contains(Language :), li, a[href*=/dls/]").forEach { element ->
            when (element.normalName()) {
                "p" -> sections += element.selectFirst("strong")!!.text() to mutableMapOf()
                "li" -> sections += element.textBeforeLinks() to mutableMapOf()
                else -> sections.lastOrNull()?.second?.getOrPut(element.text().uppercase()) { element.attr("href") }
            }
        }
        return sections.mapNotNull { (name, links) ->
            val urls = READABLE_LINKS.mapNotNull(links::get)
            if (urls.isEmpty()) null else Download(name, urls)
        }
    }
}

private fun Element.textBeforeLinks() = selectFirst("a")?.let { text().substringBefore(it.text()) }.orEmpty().trimEnd { it == ':' || it.isWhitespace() }

/** A file of a post, with the [links] to it that can be read, the site's own server first. */
class Download(val name: String, val links: List<String>)

const val TAG_PREFIX = "tag/"

private val READABLE_LINKS = listOf("DOWNLOAD NOW", "MAIN SERVER", "MIRROR DOWNLOAD", "PIXELDRAIN")

// A single issue, not several like "#1 – 6" or "#0, 14"
private val ISSUE_REGEX = Regex("""#(\d+(?:\.\d+)?)(?![\d.,]| [–-] \d)""")

private fun String.unescape() = Parser.unescapeEntities(this, false)
