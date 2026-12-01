package keiyoushi.utils

import keiyoushi.source.model.AppSupport
import keiyoushi.source.model.SManga
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sets [SManga.description], as Markdown, and the [SManga.rating], [SManga.altTitles], [SManga.trackers],
 * [SManga.externalLinks] and [SManga.originalLanguage] the block adds to. Those are not printed here: on an app without
 * one of them, the conversion to the app's manga prints it after the description, under its label in the source's
 * [lang] (core/assets/strings.json), unless the source prints it in place (`inPlace`) or leaves it out
 * ([SManga.fallbackLeavesOut]).
 *
 * The text sections come in call order, separated by a blank line, except a run of `info` and `field`, which share
 * one line. Site text is escaped; null, blank and empty input adds nothing.
 *
 * ```
 * describe(lang) {
 *     rating(percentOf(score, max = 10), votes = votes)
 *     field("Type", type)
 *     description(document.selectFirst(".synopsis")) // or plain text
 *     field("Publisher", publisher)
 *     altTitles(altTitles)
 *     trackers(SManga.Tracker.AniList to anilistId)
 *     links(listOf("Official" to officialUrl))
 * }
 * sexualContent = SManga.SexualContent.Suggestive
 * ```
 */
fun SManga.describe(lang: String, block: MangaDescription.() -> Unit) {
    val details = MangaDetails(title.trim().ifEmpty { null })
    val labels = DescriptionLabels(lang)
    description = MangaDescription(details, labels).apply(block).build()
    details.setOn(this)
    descriptionLanguage = lang
}

/** The block of [SManga.describe]; see there. */
class MangaDescription internal constructor(private val details: MangaDetails, private val labels: DescriptionLabels) {
    private val text = mutableListOf<MarkdownDescription.Builder.() -> Unit>()

    /** Sets the rating, [score] from 0 to 100 from [votes] votes. */
    fun rating(score: Int?, votes: Int? = null) {
        if (score != null && score in 0..100) details.rating = SManga.Rating(score, votes)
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
        languageTagOf(tag)?.let { details.originalLanguage = it }
    }

    /**
     * Sets alternative titles, without blanks, repeats and the title. With [inPlace], also prints them here on apps
     * without `altTitles` (and leaves them out of the fallback).
     */
    fun altTitles(titles: Collection<String>, inPlace: Boolean = false) {
        val shown = details.altTitles(titles.mapNotNull { it.nonBlank() }.distinct(), inPlace) ?: return
        text += { altTitles(shown, labels.altTitles) }
    }

    /** Sets tracker entries, tracker to the site's id; the first of a repeated tracker wins. */
    fun trackers(vararg ids: Pair<SManga.Tracker, Any?>) = details.trackers(trackerIds(ids.toList()))

    /**
     * Sets links, pairs of link text and absolute http(s) URL; [language]: of what they link to. A tracker's page goes
     * to the trackers. With [inPlace], also prints the others here on apps without `externalLinks` (and leaves them
     * out of the fallback).
     */
    fun links(links: Collection<Pair<String, String?>>, language: String? = null, inPlace: Boolean = false) {
        val shown = details.links(links, language, inPlace) ?: return
        text += { links(shown.map { it.label to it.url }, labels.links) }
    }

    internal fun build(): String? = MarkdownDescription.Builder().apply { text.forEach { it() } }.build()
}

/** [value] out of [max] as a score from 0 to 100, rounded, or null when it isn't a number on that scale. */
fun percentOf(value: Number?, max: Number): Int? = value?.toDouble()?.takeIf { it.isFinite() }
    ?.let { (it / max.toDouble() * 100).roundToInt() }?.takeIf { it in 0..100 }

/** [value] as a BCP 47 language tag (`"pt-br"` gives `"pt-BR"`), or null when it isn't one. */
fun languageTagOf(value: String?): String? = value.nonBlank()?.takeIf(LANGUAGE_TAG::matches)
    ?.let { Locale.forLanguageTag(it).toLanguageTag() }?.takeIf { it != "und" }

/** [links], pairs of link text and absolute http(s) URL, as [SManga.ExternalLink]s; [language]: BCP 47 tag of what they link to. */
fun linksOf(links: Collection<Pair<String, String?>>, language: String? = null): List<SManga.ExternalLink> {
    val tag = languageTagOf(language)
    return links.mapNotNull { (text, url) ->
        val href = url?.trim()?.toHttpUrlOrNull()?.toString() ?: return@mapNotNull null
        text.nonBlank()?.let { SManga.ExternalLink(it, href, tag) }
    }
}

/** [SManga.trackers] entries of [ids], tracker to the site's id; the first of a repeated tracker wins. */
fun trackersOf(vararg ids: Pair<SManga.Tracker, Any?>): Map<SManga.Tracker, String> = trackerIds(ids.toList())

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

// What a `describe` block sets on the manga rather than printing
internal class MangaDetails(private val title: String?) {
    var rating: SManga.Rating? = null
    private val altTitles = mutableListOf<String>()
    private val trackers = linkedMapOf<SManga.Tracker, String>()
    private val links = mutableListOf<SManga.ExternalLink>()
    var originalLanguage: String? = null
    private val printedInPlace = mutableSetOf<String>()

    // The titles to print in place, or null
    fun altTitles(titles: List<String>, inPlace: Boolean): List<String>? {
        val kept = titles.filter { it != title }
        kept.filterNotTo(altTitles) { it in altTitles }
        if (inPlace) printedInPlace += "altTitles"
        return kept.takeIf { inPlace && !AppSupport.altTitles }
    }

    // The links to print in place, or null; a tracker's page goes to the trackers
    fun links(links: Collection<Pair<String, String?>>, language: String?, inPlace: Boolean): List<SManga.ExternalLink>? {
        val (trackerPages, others) = links.partition { (_, url) -> trackerOf(url) != null }
        trackers(trackerIds(trackerPages.mapNotNull { (_, url) -> trackerOf(url) }))
        val kept = linksOf(others, language)
        kept.forEach { link -> if (this.links.none { it.url == link.url }) this.links += link }
        if (inPlace) printedInPlace += "externalLinks"
        return kept.takeIf { inPlace && !AppSupport.externalLinks }
    }

    fun trackers(ids: Map<SManga.Tracker, String>) = ids.forEach { (tracker, id) -> trackers.putIfAbsent(tracker, id) }

    fun setOn(manga: SManga) {
        rating?.let { manga.rating = it }
        if (altTitles.isNotEmpty()) manga.altTitles = altTitles.toList()
        if (trackers.isNotEmpty()) manga.trackers = trackers.toMap()
        if (links.isNotEmpty()) manga.externalLinks = links.toList()
        originalLanguage?.let { manga.originalLanguage = it }
        // Printed in place on apps without them, so never again by the fallback
        manga.fallbackLeavesOut += printedInPlace
    }
}

/**
 * The description with what the app can't show itself added: the rating (or score) on top, then the original
 * language, alternative titles, trackers and links after it. The only place these are printed.
 */
internal fun SManga.fallbackDescription(): String? = fallbackDescription { flag -> flag }

internal fun SManga.fallbackDescription(appShows: (Boolean) -> Boolean): String? = fallbackDescription { flag, member -> appShows(flag) || member in fallbackLeavesOut }

private fun SManga.fallbackDescription(leftOut: SManga.(Boolean, String) -> Boolean): String? {
    // An app with the rating, or the older score the conversion sets from it, shows it itself
    val shownRating = rating?.takeUnless { leftOut(AppSupport.rating || AppSupport.score, "rating") }
    val labels = DescriptionLabels(descriptionLanguage ?: "en")
    return MarkdownDescription.Builder().apply {
        shownRating?.let { rating(it.score / 10.0, 10, it.votes) }
        markdown(description)
        if (!leftOut(AppSupport.originalLanguage, "originalLanguage")) originalLanguage(originalLanguage, labels.originalLanguage, labels.locale)
        if (!leftOut(AppSupport.altTitles, "altTitles")) altTitles(altTitles, labels.altTitles)
        if (!leftOut(AppSupport.trackers, "trackers")) trackers(trackers, labels.trackers)
        if (!leftOut(AppSupport.externalLinks, "externalLinks")) links(externalLinks.map { it.label to it.url }, labels.links)
    }.build()
}

/** The tracker and id of a tracker's page for a manga, or null for any other url. */
fun trackerOf(url: String?): Pair<SManga.Tracker, String>? {
    val parsed = url?.trim()?.toHttpUrlOrNull() ?: return null
    val host = parsed.host.removePrefix("www.")
    val tracker = SManga.Tracker.entries.firstOrNull { tracker -> tracker.pages.hosts.any { it.removePrefix("www.") == host } } ?: return null
    val path = tracker.pages.path
    val segments = parsed.pathSegments.filter(String::isNotEmpty)
    val id = when {
        path == null -> segments.getOrNull(0)
        segments.firstOrNull() == path -> segments.getOrNull(1)
        else -> null
    }?.nonBlank() ?: return null
    return tracker to id
}

/** The tracker's name as it writes it. */
internal val SManga.Tracker.title get() = pages.title

/** The tracker's page for the manga with [id]. */
internal fun SManga.Tracker.url(id: String) = when {
    // MangaUpdates' old numeric ids only open on the old page
    this == SManga.Tracker.MangaUpdates && id.all(Char::isDigit) -> "https://${pages.hosts.first()}/series.html?id=$id"
    else -> "https://${pages.hosts.first()}/" + (pages.path?.let { "$it/" } ?: "") + id
}

// A tracker's manga pages: https://<host>/<path>/<id>; the first host for the pages printed, others that sites link;
// no path: right after the host
private class TrackerPages(val title: String, val hosts: List<String>, val path: String?)

private val SManga.Tracker.pages get() = when (this) {
    SManga.Tracker.AniList -> TrackerPages("AniList", listOf("anilist.co"), "manga")
    SManga.Tracker.Bangumi -> TrackerPages("Bangumi", listOf("bgm.tv"), "subject")
    SManga.Tracker.Comick -> TrackerPages("Comick", listOf("comick.io", "comick.dev"), "comic")
    SManga.Tracker.Hikka -> TrackerPages("Hikka", listOf("hikka.io"), "manga")
    SManga.Tracker.Kitsu -> TrackerPages("Kitsu", listOf("kitsu.app"), "manga")
    SManga.Tracker.MangaBaka -> TrackerPages("MangaBaka", listOf("mangabaka.org"), null)
    SManga.Tracker.MangaUpdates -> TrackerPages("MangaUpdates", listOf("www.mangaupdates.com"), "series")
    SManga.Tracker.MyAnimeList -> TrackerPages("MyAnimeList", listOf("myanimelist.net"), "manga")
    SManga.Tracker.Shikimori -> TrackerPages("Shikimori", listOf("shikimori.io"), "mangas")
    SManga.Tracker.AnimePlanet -> TrackerPages("Anime-Planet", listOf("www.anime-planet.com"), "manga")
    SManga.Tracker.NovelUpdates -> TrackerPages("NovelUpdates", listOf("www.novelupdates.com"), "series")
}

// describe's section labels in a source's language (core/assets/strings.json), English where it has none
internal class DescriptionLabels(lang: String) {
    val locale: Locale = Locale.forLanguageTag(languageTagOf(lang) ?: lang)
    private val strings = (languageTagOf(lang) ?: lang).let { TRANSLATIONS[it] ?: TRANSLATIONS[it.substringBefore('-')].orEmpty() }

    private fun label(key: String) = strings[key] ?: TRANSLATIONS.getValue("en").getValue(key)

    val originalLanguage get() = label("descriptionOriginalLanguage")
    val altTitles get() = label("descriptionAltTitles")
    val trackers get() = label("descriptionTrackers")
    val links get() = label("descriptionLinks")
}

private val TRANSLATIONS: Map<String, Map<String, String>> by lazy {
    val loader = DescriptionLabels::class.java.classLoader!!
    // In unit tests the file is a plain resource
    val stream = loader.getResourceAsStream("assets/strings.json") ?: loader.getResourceAsStream("strings.json")!!
    stream.use { Json.decodeFromString<Map<String, Map<String, String>>>(it.reader().readText()) }
}

/** Keeps [stored]'s details that [SManga.describe] sets, its content rating and original language, where this manga has none. */
internal fun SManga.keepDetailsOf(stored: SManga) {
    if (this === stored) return
    if (rating == null) rating = stored.rating
    if (altTitles.isEmpty() && stored.altTitles.isNotEmpty()) altTitles = stored.altTitles
    if (trackers.isEmpty() && stored.trackers.isNotEmpty()) trackers = stored.trackers
    if (externalLinks.isEmpty() && stored.externalLinks.isNotEmpty()) externalLinks = stored.externalLinks
    if (originalLanguage == null) stored.originalLanguage?.let { originalLanguage = it }
    if (sexualContent == SManga.SexualContent.Safe) stored.sexualContent.takeIf { it != SManga.SexualContent.Safe }?.let { sexualContent = it }
}

internal fun trackerIds(ids: Collection<Pair<SManga.Tracker, Any?>>): Map<SManga.Tracker, String> {
    val kept = linkedMapOf<SManga.Tracker, String>()
    ids.forEach { (tracker, id) -> id?.toString().nonBlank()?.let { kept.putIfAbsent(tracker, it) } }
    return kept
}

private fun String?.nonBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private val LANGUAGE_TAG = Regex("""^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$""")
