package keiyoushi.utils

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sets [SManga.description] to Markdown built by a [MarkdownDescription.Builder], in a fixed layout:
 * 1. the rating;
 * 2. the block's text ([MangaDescription.description], [MangaDescription.info], [MangaDescription.field], ...) in call
 *    order, a run of `info` and `field` sharing one line;
 * 3. the original language, alternative titles, trackers and links, in that order, each under its own label in the
 *    source's [lang] (core/assets/strings.json, English where it has none).
 *
 * A source setting decides only whether a section is added. Site text is escaped; null, blank and empty input adds
 * nothing.
 *
 * ```
 * describe(lang) {
 *     rating(percentOf(score, max = 10), votes = votes)
 *     field("Type", type)
 *     description(document.selectFirst(".synopsis")) // or plain text
 *     field("Publisher", publisher)
 *     altTitles(altTitles)
 *     trackers(Tracker.ANILIST to anilistId)
 *     links(listOf("Official" to officialUrl))
 * }
 * ```
 */
fun SManga.describe(lang: String, block: MangaDescription.() -> Unit) {
    description = MangaDescription(runCatching { title }.getOrNull()?.trim()?.ifEmpty { null }).apply(block).build(lang)
}

/** The block of [SManga.describe]; see there. */
class MangaDescription internal constructor(private val title: String?) {
    private var rating: Pair<Int, Int?>? = null
    private val text = mutableListOf<MarkdownDescription.Builder.() -> Unit>()
    private var originalLanguage: String? = null
    private val altTitles = mutableListOf<String>()
    private val trackers = linkedMapOf<Tracker, String>()
    private val links = linkedMapOf<String, String>()

    /** Sets the rating, [score] from 0 to 100 from [votes] votes; shown first, out of 10. */
    fun rating(score: Int?, votes: Int? = null) {
        if (score != null && score in 0..100) rating = score to votes
    }

    /** Adds [facts], separated by dots. */
    fun info(vararg facts: String?) {
        text += { info(*facts) }
    }

    /** Adds plain [text]. */
    fun description(text: String?) {
        this.text += { description(text) }
    }

    /** Adds the content of [html] with [toMarkdown]. */
    fun description(html: Element?, keepNewlines: Boolean = false) {
        text += { description(html, keepNewlines) }
    }

    /** Adds [markdown] as it is, for text that is Markdown already. */
    fun markdown(markdown: String?) {
        text += { markdown(markdown) }
    }

    /** Adds [value] after a bold [label]. */
    fun field(label: String, value: String?) {
        text += { field(label, value) }
    }

    /** Adds [values], separated by commas, after a bold [label]. */
    fun field(label: String, values: Collection<String>) {
        text += { field(label, values) }
    }

    /** Adds a horizontal rule (`---`). */
    fun separator() {
        text += { separator() }
    }

    /** Sets the original language to the BCP 47 [tag]; ignored when it isn't one. */
    fun originalLanguage(tag: String?) {
        languageTagOf(tag)?.let { originalLanguage = it }
    }

    /** Adds alternative titles, without blanks, repeats and the title. */
    fun altTitles(titles: Collection<String>) {
        titles.mapNotNull { it.nonBlank() }.filter { it != title && it !in altTitles }.distinct().forEach { altTitles += it }
    }

    /** Adds tracker entries, [Tracker] to the site's id; the first of a repeated tracker wins. */
    fun trackers(vararg ids: Pair<Tracker, Any?>) {
        ids.forEach { (tracker, id) -> id?.toString().nonBlank()?.let { trackers.putIfAbsent(tracker, it) } }
    }

    /**
     * Adds links, pairs of link text and absolute http(s) URL; a repeated URL is left out. A tracker's page goes to the
     * trackers instead.
     */
    fun links(links: Collection<Pair<String, String?>>) {
        links.forEach { (label, url) ->
            val href = url?.trim()?.toHttpUrlOrNull() ?: return@forEach
            val tracker = Tracker.fromUrl(href)
            when {
                tracker != null -> trackers.putIfAbsent(tracker.first, tracker.second)
                else -> label.nonBlank()?.let { this.links.putIfAbsent(href.toString(), it) }
            }
        }
    }

    internal fun build(lang: String): String? {
        val sourceTag = languageTagOf(lang) ?: lang
        val labels = TRANSLATIONS[sourceTag] ?: TRANSLATIONS[sourceTag.substringBefore('-')].orEmpty()
        fun label(key: String) = labels[key] ?: TRANSLATIONS.getValue("en").getValue(key)
        return MarkdownDescription.Builder().apply {
            rating?.let { (score, votes) -> rating(score / 10.0, 10, votes) }
            text.forEach { it() }
            originalLanguage?.let { tag ->
                val name = Locale.forLanguageTag(tag).getDisplayLanguage(Locale.forLanguageTag(sourceTag)).ifEmpty { tag }
                markdown("**${label("descriptionOriginalLanguage").escapeMarkdown()}:** ${name.escapeMarkdown()}")
            }
            altTitles(altTitles, label("descriptionAltTitles"))
            links(trackers.map { (tracker, id) -> tracker.title to tracker.url(id) }, label("descriptionTrackers"))
            links(links.map { (url, label) -> label to url }, label("descriptionLinks"))
        }.build()
    }
}

/**
 * A tracker and its series pages: `https://<host>/<path>/<id>`; no path: right after the host.
 */
enum class Tracker(internal val title: String, private val host: String, private val path: String?) {
    ANILIST("AniList", "anilist.co", "manga"),
    MYANIMELIST("MyAnimeList", "myanimelist.net", "manga"),
    KITSU("Kitsu", "kitsu.app", "manga"),
    MANGAUPDATES("MangaUpdates", "www.mangaupdates.com", "series"),
    ANIMEPLANET("Anime-Planet", "www.anime-planet.com", "manga"),
    MANGABAKA("MangaBaka", "mangabaka.org", null),
    SHIKIMORI("Shikimori", "shikimori.io", "mangas"),
    NOVELUPDATES("NovelUpdates", "www.novelupdates.com", "series"),
    ;

    internal fun url(id: String) = when {
        // MangaUpdates' old numeric ids only open on the old page
        this == MANGAUPDATES && id.all(Char::isDigit) -> "https://$host/series.html?id=$id"
        else -> "https://$host/" + (path?.let { "$it/" } ?: "") + id
    }

    internal companion object {
        // The tracker and id of a tracker's series page, or null for any other url
        fun fromUrl(url: HttpUrl): Pair<Tracker, String>? {
            val host = url.host.removePrefix("www.")
            val tracker = entries.firstOrNull { it.host.removePrefix("www.") == host } ?: return null
            val segments = url.pathSegments.filter(String::isNotEmpty)
            val id = when {
                tracker.path == null -> segments.getOrNull(0)
                segments.firstOrNull() == tracker.path -> segments.getOrNull(1)
                else -> null
            }?.nonBlank() ?: return null
            return tracker to id
        }
    }
}

// The section labels by language (core/assets/strings.json)
private val TRANSLATIONS: Map<String, Map<String, String>> by lazy {
    val loader = MangaDescription::class.java.classLoader!!
    // In unit tests the file is a plain resource
    val stream = loader.getResourceAsStream("assets/strings.json") ?: loader.getResourceAsStream("strings.json")!!
    stream.use { Json.decodeFromString<Map<String, Map<String, String>>>(it.reader().readText()) }
        .mapValues { (_, strings) -> strings.filterKeys { it.startsWith("description") } }
}

/** [value] out of [max] as a score from 0 to 100, rounded, or null when it isn't a number on that scale. */
fun percentOf(value: Number?, max: Number): Int? = value?.toDouble()?.takeIf { it.isFinite() }
    ?.let { (it / max.toDouble() * 100).roundToInt() }?.takeIf { it in 0..100 }

private fun languageTagOf(value: String?): String? = value.nonBlank()?.takeIf(LANGUAGE_TAG::matches)
    ?.let { Locale.forLanguageTag(it).toLanguageTag() }?.takeIf { it != "und" }

private fun String?.nonBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private val LANGUAGE_TAG = Regex("""^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$""")
