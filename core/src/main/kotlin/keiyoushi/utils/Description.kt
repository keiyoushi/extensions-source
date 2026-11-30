package keiyoushi.utils

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.preview.PreviewApp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sets [SManga.description], as Markdown, and the [SManga.rating] (with its [SManga.score]),
 * [SManga.altTitles], [SManga.trackers], [SManga.links] and [SManga.originalLanguage] it adds. What the app has a member for (and so shows
 * itself) is left out of the description.
 *
 * Only the properties the block adds to are set. To set one without printing it, assign it after `describe`, using
 * [rate], [linksOf] and [trackersOf] for the same checks.
 *
 * Sections come in call order, separated by a blank line, except a run of [MangaDescription.info] and
 * [MangaDescription.field], which share one line. Site text is escaped; null, blank and empty input adds nothing.
 *
 * ```
 * describe {
 *     rating(score, votes = votes)
 *     field("Type", type)
 *     separator()
 *     description(document.selectFirst(".synopsis")) // or plain text
 *     field("Publisher", publisher)
 *     altTitles(altTitles)
 *     trackers(Tracker.ANILIST to anilistId)
 *     links(listOf("Official" to officialUrl))
 * }
 * sexualContent = SManga.SexualContent.Suggestive
 * ```
 */
fun SManga.describe(block: MangaDescription.() -> Unit) = describe(shownByApp(), block)

// The members the app has, by the names describe's sections go by
private fun shownByApp(): Set<String> = buildSet {
    if (PreviewApp.SManga.rating) add("rating")
    if (PreviewApp.SManga.altTitles) add("altTitles")
    if (PreviewApp.SManga.trackers) add("trackers")
    if (PreviewApp.SManga.links) add("links")
    if (PreviewApp.SManga.originalLanguage) add("originalLanguage")
}

internal fun SManga.describe(shown: Set<String>, block: MangaDescription.() -> Unit) {
    val builder = MangaDescription(shown, titleOrNull()).apply(block)
    description = builder.build()
    builder.setDetails(this)
}

/**
 * Sets [SChapter.contentAccess] to [access] and marks a [SChapter.ContentAccess.Locked] or
 * [SChapter.ContentAccess.Scheduled] chapter's [SChapter.name] with `🔒` unless the app has `contentAccess` and shows it
 * itself. Call it after setting the name; put the site's own wording (e.g. "free in 3 days") in [SChapter.note].
 */
fun SChapter.markAccess(access: SChapter.ContentAccess) = markAccess(access, appShowsAccess = PreviewApp.SChapter.contentAccess)

internal fun SChapter.markAccess(access: SChapter.ContentAccess, appShowsAccess: Boolean) {
    contentAccess = access
    val locked = access == SChapter.ContentAccess.Locked || access is SChapter.ContentAccess.Scheduled
    if (locked && !appShowsAccess && !name.startsWith(LOCK)) name = LOCK + name
}

/** Sets [SManga.rating] to [value] out of [max], from [votes] votes, and [SManga.score] to its percentile. */
fun SManga.rate(value: Number?, max: Int = 10, votes: Number? = null) {
    ratingOf(value, max, votes)?.let { rate(it) }
}

internal fun SManga.rate(rating: SManga.Rating) {
    if (rating.value !in 0.0..rating.max.toDouble()) return
    this.rating = rating
    score = (rating.value / rating.max * 100).roundToInt()
}

/** [value] as a BCP 47 language tag (`"pt-br"` gives `"pt-BR"`), or null when it isn't one. */
fun languageTagOf(value: String?): String? = value.nonBlank()?.takeIf(LANGUAGE_TAG::matches)
    ?.let { Locale.forLanguageTag(it).toLanguageTag() }?.takeIf { it != "und" }

/** [links], pairs of link text and absolute http(s) URL, as [SManga.Link]s; [language]: BCP 47 tag of the edition they link to. */
fun linksOf(links: Collection<Pair<String, String?>>, language: String? = null): List<SManga.Link> {
    val tag = languageTagOf(language)
    return links.mapNotNull { (text, url) ->
        val href = url?.trim()?.toHttpUrlOrNull()?.toString() ?: return@mapNotNull null
        text.nonBlank()?.let { SManga.Link(it, href, tag) }
    }
}

/** [SManga.trackers] entries of [ids], [Tracker] to the site's id; the first of a repeated tracker wins. */
fun trackersOf(vararg ids: Pair<Tracker, Any?>): Map<String, String> = trackerIds(ids.toList()).mapKeys { it.key.key }

/** [SManga.trackers] entries of the tracker pages among [urls]. */
fun trackersOf(urls: Collection<String?>): Map<String, String> = trackerIds(urls.mapNotNull(Tracker::fromUrl)).mapKeys { it.key.key }

/** Splits these links into tracker pages (see [Tracker.fromUrl]) and the rest, both in order; [url] gives a link's URL. */
fun <T> Collection<T>.partitionTrackers(url: (T) -> String?): Pair<List<T>, List<T>> = partition { Tracker.fromUrl(url(it)) != null }

/**
 * The [SManga.SexualContent] of a rating on MangaDex's scale (`safe`, `suggestive`, `erotica`, `pornographic`), which
 * sites built on its data share, or null for any other value. The scale has no step for [SManga.SexualContent.Sensual].
 */
fun sexualContentOf(value: String?): SManga.SexualContent? = when (value?.trim()?.lowercase()) {
    "safe" -> SManga.SexualContent.Safe
    "suggestive" -> SManga.SexualContent.Suggestive
    "erotica" -> SManga.SexualContent.Erotic
    "pornographic" -> SManga.SexualContent.Pornographic
    else -> null
}

/** Builds a manga description for [SManga.describe]; see there. */
class MangaDescription internal constructor(private val shown: Set<String>, private val title: String? = null) {
    private val sections = mutableListOf<String>()
    private var lastIsInline = false
    private var lastIsRating = false

    // Named apart from the SManga properties, which a source's `describe { }` block can read
    private var keptRating: SManga.Rating? = null
    private val keptAltTitles = mutableListOf<String>()
    private val keptTrackers = linkedMapOf<Tracker, String>()
    private val keptLinks = mutableListOf<SManga.Link>()
    private var keptOriginalLanguage: String? = null

    private fun add(section: String?) {
        if (section.isNullOrBlank()) return
        sections += section
        endRun()
    }

    private fun addInline(text: String?) {
        if (text.isNullOrBlank()) return
        when {
            lastIsRating -> sections[sections.lastIndex] += "\n$text"
            lastIsInline -> sections[sections.lastIndex] += " · $text"
            else -> sections += text
        }
        lastIsInline = true
        lastIsRating = false
    }

    private fun endRun() {
        lastIsInline = false
        lastIsRating = false
    }

    /** Adds [rating], out of [max], as stars followed by the number and the [votes] count, on its own line. */
    fun rating(rating: Number?, max: Int = 10, votes: Number? = null) {
        val kept = ratingOf(rating, max, votes) ?: return
        keptRating = kept
        if ("rating" in shown) return endRun()
        val number = BigDecimal(kept.value.toString()).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        add("${ratingStars(kept.value, max)} $number" + (votes?.let { count -> " ($count)" } ?: ""))
        lastIsRating = true
    }

    /** Adds [facts], separated by dots. */
    fun info(vararg facts: String?) = addInline(facts.filterNot { it.isNullOrBlank() }.joinToString(" · ") { it!!.trim().escapeMarkdown() })

    /** Adds plain [text]. */
    fun description(text: String?) = add(text?.trim()?.escapeMarkdown())

    /** Adds the content of [html] with [toMarkdown]. */
    fun description(html: Element?, keepNewlines: Boolean = false) = add(html?.toMarkdown(keepNewlines))

    /** Adds [markdown] as it is, for text that is Markdown already. */
    fun markdown(markdown: String?) = add(markdown?.trim())

    /** Adds [value] after a bold [label] (a trailing colon is dropped). */
    fun field(label: String, value: String?) {
        val text = value.nonBlank() ?: return
        addInline("**${label.trim().removeSuffix(":").trim().escapeMarkdown()}:** ${text.escapeMarkdown()}")
    }

    /**
     * Adds the original language's [name] like [field], and sets [SManga.originalLanguage] to [tag] when it's a BCP 47
     * tag. Left out of the description where the app has `originalLanguage`.
     */
    fun originalLanguage(name: String?, tag: String?, label: String = "Original Language") {
        languageTagOf(tag)?.let { keptOriginalLanguage = it }
        if ("originalLanguage" !in shown) field(label, name)
    }

    /** Adds [values], separated by commas, like [field]. */
    fun field(label: String, values: Collection<String>) = field(label, values.filterNot { it.isBlank() }.joinToString { it.trim() })

    /** Adds [titles] as a list under [label] (a trailing colon is dropped), without blanks, repeats and the title. */
    fun altTitles(titles: Collection<String>, label: String = "Alternative Names") {
        val kept = titles.mapNotNull { it.nonBlank() }.distinct().filter { it != title?.trim() }.ifEmpty { return }
        kept.filterNotTo(keptAltTitles) { it in keptAltTitles }
        if ("altTitles" in shown) return endRun()
        add(markdownList(label.trim().removeSuffix(":").trim(), kept.map { it.escapeMarkdown() }))
    }

    /** Adds [links], pairs of link text and URL, as a list under [label]; [language]: of the edition they link to. */
    fun links(links: Collection<Pair<String, String?>>, label: String = "Links", language: String? = null) {
        val kept = linksOf(links, language).ifEmpty { return }
        kept.forEach { link -> if (keptLinks.none { it.url == link.url }) keptLinks += link }
        if ("links" in shown) return endRun()
        add(markdownList(label, kept.map { "[${it.label.escapeMarkdown()}](${it.url.encodeMarkdownUrl()})" }))
    }

    /** Adds tracker entries, [Tracker] to the site's id, as a list of links to their pages under "Trackers". */
    fun trackers(vararg ids: Pair<Tracker, Any?>) = addTrackers(
        trackerIds(ids.toList()).map { (tracker, id) -> Triple(tracker, id, tracker.url(id)) },
    )

    /** Adds the tracker pages among [urls] like [trackers], linking the URLs as given; other urls are left out, so give them to [links]. */
    fun trackers(urls: Collection<String?>) = addTrackers(
        urls.mapNotNull { url -> Tracker.fromUrl(url)?.let { (tracker, id) -> Triple(tracker, id, url!!.trim()) } },
    )

    // Tracker, id and the page to print
    private fun addTrackers(entries: List<Triple<Tracker, String, String>>) {
        val kept = entries.filter { (tracker, _, _) -> tracker !in keptTrackers }.distinctBy { it.first }.ifEmpty { return }
        kept.forEach { (tracker, id, _) -> keptTrackers[tracker] = id }
        if ("trackers" in shown) return endRun()
        add(markdownList("Trackers", kept.map { (tracker, _, page) -> "[${tracker.title}](${page.encodeMarkdownUrl()})" }))
    }

    /** Adds a horizontal rule (`---`). */
    fun separator() = add(SEPARATOR)

    internal fun setDetails(manga: SManga) {
        keptRating?.let { manga.rate(it) }
        if (keptAltTitles.isNotEmpty()) manga.altTitles = keptAltTitles.toList()
        if (keptTrackers.isNotEmpty()) manga.trackers = keptTrackers.mapKeys { (tracker, _) -> tracker.key }
        if (keptLinks.isNotEmpty()) manga.links = keptLinks.toList()
        keptOriginalLanguage?.let { manga.originalLanguage = it }
    }

    internal fun build(): String? {
        val kept = sections.fold(mutableListOf<String>()) { kept, section ->
            if (section != SEPARATOR || (kept.isNotEmpty() && kept.last() != SEPARATOR)) kept += section
            kept
        }
        if (kept.lastOrNull() == SEPARATOR) kept.removeAt(kept.lastIndex)
        return kept.joinToString("\n\n").ifEmpty { null }
    }

    private companion object {
        const val SEPARATOR = "---"
    }
}

/** A tracker, with its [key] in [SManga.trackers] and its series page. */
enum class Tracker(val key: String, internal val title: String, private val page: String) {
    ANILIST("anilist", "AniList", "https://anilist.co/manga/"),
    MYANIMELIST("myanimelist", "MyAnimeList", "https://myanimelist.net/manga/"),
    KITSU("kitsu", "Kitsu", "https://kitsu.app/manga/"),
    MANGAUPDATES("mangaupdates", "MangaUpdates", "https://www.mangaupdates.com/series/"),
    ANIMEPLANET("animeplanet", "Anime-Planet", "https://www.anime-planet.com/manga/"),
    MANGABAKA("mangabaka", "MangaBaka", "https://mangabaka.org/"),
    SHIKIMORI("shikimori", "Shikimori", "https://shikimori.io/mangas/"),
    NOVELUPDATES("novelupdates", "NovelUpdates", "https://www.novelupdates.com/series/"),
    ;

    // MangaUpdates' old numeric ids only open on the old page
    internal fun url(id: String) = if (this == MANGAUPDATES && id.all(Char::isDigit)) "https://www.mangaupdates.com/series.html?id=$id" else page + id

    companion object {
        /** The tracker and id of a tracker's series page, or null for any other url. */
        fun fromUrl(url: String?): Pair<Tracker, String>? {
            val parsed = url?.trim()?.toHttpUrlOrNull() ?: return null
            val host = parsed.host.removePrefix("www.")
            val segments = parsed.pathSegments.filter(String::isNotEmpty)
            fun at(index: Int) = segments.getOrNull(index)?.nonBlank()
            return when {
                host == "anilist.co" && at(0) == "manga" -> at(1)?.let { ANILIST to it }
                host == "myanimelist.net" && at(0) == "manga" -> at(1)?.let { MYANIMELIST to it }
                (host == "kitsu.app" || host == "kitsu.io") && at(0) == "manga" -> at(1)?.let { KITSU to it }
                host == "mangaupdates.com" && at(0) == "series" -> at(1)?.let { MANGAUPDATES to it }
                host == "mangaupdates.com" && at(0) == "series.html" -> parsed.queryParameter("id")?.let { MANGAUPDATES to it }
                host == "anime-planet.com" && at(0) == "manga" -> at(1)?.let { ANIMEPLANET to it }
                host == "mangabaka.org" || host == "mangabaka.dev" -> at(0)?.let { MANGABAKA to it }
                // The page's "z116778-chainsaw-man" and "116778" are the API's id 116778
                host.startsWith("shikimori.") && at(0) == "mangas" -> at(1)?.let(SHIKIMORI_ID::find)?.let { SHIKIMORI to it.groupValues[1] }
                host == "novelupdates.com" && at(0) == "series" -> at(1)?.let { NOVELUPDATES to it }
                else -> null
            }
        }
    }
}

/** Keeps [stored]'s details that [SManga.describe] sets, its content rating and original language, where this manga has none. */
internal fun SManga.keepDetailsOf(stored: SManga) {
    if (this === stored) return
    if (rating == null) stored.rating?.let { rate(it) }
    if (altTitles.isEmpty() && stored.altTitles.isNotEmpty()) altTitles = stored.altTitles
    if (trackers.isEmpty() && stored.trackers.isNotEmpty()) trackers = stored.trackers
    if (links.isEmpty() && stored.links.isNotEmpty()) links = stored.links
    if (originalLanguage == null) stored.originalLanguage?.let { originalLanguage = it }
    if (sexualContent == SManga.SexualContent.Safe) stored.sexualContent.takeIf { it != SManga.SexualContent.Safe }?.let { sexualContent = it }
}

private const val LOCK = "🔒 "

private fun ratingOf(value: Number?, max: Int, votes: Number?): SManga.Rating? {
    // Through the decimal text, so a Float such as 9.1f stays 9.1
    val kept = value?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() && max > 0 } ?: return null
    return SManga.Rating(kept, max, votes?.toLong()?.takeIf { it >= 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt())
}

private fun trackerIds(ids: Collection<Pair<Tracker, Any?>>): Map<Tracker, String> {
    val kept = linkedMapOf<Tracker, String>()
    ids.forEach { (tracker, id) -> id?.toString().nonBlank()?.let { kept.putIfAbsent(tracker, it) } }
    return kept
}

// The title, when the source set it before describe
private fun SManga.titleOrNull(): String? = try {
    title
} catch (_: UninitializedPropertyAccessException) {
    null
}

private fun String?.nonBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private val SHIKIMORI_ID = Regex("""^[a-z]?(\d+)(?:-|$)""")

private val LANGUAGE_TAG = Regex("""^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$""")
