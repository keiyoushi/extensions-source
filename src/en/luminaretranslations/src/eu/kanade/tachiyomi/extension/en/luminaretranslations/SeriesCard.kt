package eu.kanade.tachiyomi.extension.en.luminaretranslations

import keiyoushi.source.model.SManga
import keiyoushi.utils.attrOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element

class SeriesCard(card: Element) {
    private val slug = card.absUrl("href").toHttpUrl().pathSegments[1]
    private val name = card.selectFirst(".name")!!.text()
    private val cover = card.selectFirst(".cover img")
    val search = card.attr("data-search")
    val title = card.attr("data-title")
    val genres = card.attr("data-genres").slugList()
    val tags = card.attr("data-tags").slugList()
    val status = card.attr("data-status")
    val authors = card.attr("data-author").slugList()
    val artists = card.attr("data-artist").slugList()
    val views = card.attr("data-views").toLongOrNull() ?: 0
    val updated = card.attr("data-updated").toLongOrNull() ?: 0
    val rating = card.attr("data-rating").toDoubleOrNull() ?: 0.0
    val ratings = card.attr("data-ratings").toIntOrNull() ?: 0

    fun toSManga() = SManga(
        url = slug,
        title = name,
        thumbnailUrl = cover?.largestImageUrl(),
    )
}

private fun String.slugList() = split(",").filter { it.isNotEmpty() }

// WordPress leaves out srcset for single-size uploads
internal fun Element.largestImageUrl(): String = attrOrNull("srcset")
    ?.split(",")
    ?.map { it.trim().split(" ") }
    ?.maxByOrNull { it.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0 }
    ?.first()
    ?: absUrl("src")
