package eu.kanade.tachiyomi.extension.all.hentai3

import keiyoushi.utils.tryParse
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Locale
import kotlin.time.Instant

internal fun Document.tagNames(path: String): List<String> = select("#main-info a[href*=/$path/]").map { it.cleanTag() }

internal fun getArtists(document: Document): String? = document.tagNames("artists").ifEmpty { null }?.joinToString()

internal fun getGroups(document: Document): String? = document.tagNames("groups").ifEmpty { null }?.joinToString()

// Everything listed under "Tags:", including the language and search links the site puts there
internal fun getTags(document: Document): String {
    val tags = document.select("#main-info .tag-tags a.name")
    return tags.map { it.cleanTag() }.sorted().joinToString()
}

internal fun getNumPages(document: Document): String? = document.selectFirst("#main-info div.tag-container:containsOwn(Pages:) > span")?.cleanTag()

internal fun getTime(document: Document): Long = Instant.tryParse(document.selectFirst("#main-info time")?.attr("datetime"))

internal fun getCodes(document: Document, baseUrl: String): List<Pair<String, String>> = document.select("#main-info h3 > strong").eachText().mapNotNull { code ->
    val id = code.drop(1)
    when (code.firstOrNull()) {
        'd' -> "3Hentai #$id" to "$baseUrl/d/$id"
        'g' -> "nhentai #$id" to "https://nhentai.net/g/$id"
        else -> null
    }
}

private fun Element.cleanTag(): String = text()
    .replace("(female)", "♀").replace("(male)", "♂")
    .replace(bracketRegex, "")
    .capitalizeEach()
    .trim()

private val bracketRegex by lazy { Regex("""\([^)]*\)""") }

private fun String.capitalizeEach() = this.split(" ").joinToString(" ") { s ->
    s.replaceFirstChar { sr ->
        if (sr.isLowerCase()) sr.titlecase(Locale.getDefault()) else sr.toString()
    }
}
