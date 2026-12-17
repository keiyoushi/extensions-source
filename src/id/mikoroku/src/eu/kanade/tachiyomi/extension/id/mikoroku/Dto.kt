package eu.kanade.tachiyomi.extension.id.mikoroku

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.get
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup

@Serializable
class CatalogDto(
    val exportedAtMs: Long,
    val manga: List<MangaDto>,
)

@Serializable
class MangaDto(
    val slug: String,
    val title: String?,
    val altTitle: String?,
    private val author: String?,
    private val artist: String?,
    private val desc: String?,
    val genres: List<String>?,
    private val demographic: List<String>?,
    val tags: List<String>?,
    private val femaleTags: List<String>?,
    private val maleTags: List<String>?,
    private val characters: List<String>?,
    private val circle: String?,
    private val group: String?,
    private val series: String?,
    private val serialization: String?,
    private val publication: String?,
    val rating: Double?,
    private val status: String?,
    val type: String?,
    private val nsfw: Boolean?,
    private val cover: String?,
    private val img: String?,
    val updatedAt: Long?,
    val isDraft: Boolean?,
    val deletedSlug: String?,
) {
    val isNovel get() = type.orEmpty().contains("novel")

    // Site's adult rule: the nsfw flag, else an adult type, genre or tag
    val isNsfw get() = nsfw ?: (listOfNotNull(type) + genres.orEmpty() + tags.orEmpty())
        .map { it.lowercase().replace('_', ' ').replace('-', ' ') }
        .any { it == "cg" || "cg collection" in it || ADULT_WORDS.any(it::contains) }

    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaDto.title!!
        thumbnailUrl = cover?.takeIf { it.isNotEmpty() } ?: img?.takeIf { it.isNotEmpty() }
        author = this@MangaDto.author?.takeIf { it.isNotEmpty() }
        artist = this@MangaDto.artist?.takeIf { it.isNotEmpty() }
        genres = (listOfNotNull(type?.toTypeName()) + demographic.orEmpty() + this@MangaDto.genres.orEmpty() + tags.orEmpty() + femaleTags.orEmpty() + maleTags.orEmpty())
            .distinctBy { it.lowercase() }
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@MangaDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
        rating = SManga.Rating.of(this@MangaDto.rating?.takeIf { it > 0 }, max = 10)
        altTitles = altTitle.orEmpty().split(';')
        extraInfo = listOf(
            SManga.ExtraInfo("Serialization", serialization),
            SManga.ExtraInfo("Circle", circle),
            SManga.ExtraInfo("Group", group),
            SManga.ExtraInfo("Series", series),
            SManga.ExtraInfo("Characters", characters.orEmpty()),
        )
        description = MarkdownDescription.Builder()
            .info(type?.toTypeName(), publication)
            .description(desc?.let { Jsoup.parseBodyFragment(it).body() })
            .build()
        initialized = true
    }

    private fun String.toTypeName() = split('_').joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

    companion object {
        private val ADULT_WORDS = listOf("hentai", "doujin", "smut", "adult")
    }
}

@Serializable
class BloggerFeedDto(val feed: BloggerFeed)

@Serializable
class BloggerFeed(val entry: List<BloggerEntry> = emptyList())

@Serializable
class BloggerPostDto(val entry: BloggerEntry)

@Serializable
class BloggerEntry(
    private val id: BloggerText,
    val title: BloggerText,
    val link: List<BloggerLink>,
    val updated: BloggerText,
    val content: BloggerText,
) {
    val postId get() = id.text.substringAfterLast("post-")
}

@Serializable
class BloggerText(@SerialName("\$t") val text: String)

@Serializable
class BloggerLink(val rel: String, val href: String)

@Serializable
class ChapterLinkDto(
    val num: JsonPrimitive?,
    val chapterId: JsonPrimitive?,
    val title: String?,
    private val date: JsonPrimitive?,
    private val createdAt: JsonPrimitive?,
    private val updatedAt: JsonPrimitive?,
    val isDraft: Boolean?,
) {
    val time get() = date ?: createdAt ?: updatedAt
}

@Serializable
class ChapterDocDto(
    val title: String?,
    private val date: JsonPrimitive?,
    private val createdAt: JsonPrimitive?,
    private val updatedAt: JsonPrimitive?,
    private val images: List<JsonElement>?,
    private val content: String?,
    private val html: String?,
    val isDraft: Boolean?,
) {
    val time get() = date ?: createdAt ?: updatedAt

    // Image entries are urls or {url}/{src} objects; without them the site reads the content HTML
    fun imageUrls(): List<String> = images?.mapNotNull { image ->
        (image as? JsonPrimitive)?.contentOrNull ?: (image as? JsonObject)?.let { (it["url"] ?: it["src"])?.stringOrNull }
    }?.filter { it.isNotEmpty() } ?: Jsoup.parseBodyFragment(content ?: html.orEmpty()).select("img[src]").map { it.attr("src") }
}
