package eu.kanade.tachiyomi.extension.es.shonensemanal

import eu.kanade.tachiyomi.source.model.SManga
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

private val catalogMarker = Regex("""mangaDataJson\s*=\s*"""")

internal fun Document.extractCatalog(): List<MangaDto> {
    val script = selectFirst("script:containsData(mangaDataJson)")!!.data()
    val start = script.indexOf('"', catalogMarker.find(script)!!.range.last) + 1
    val end = script.indexOf("]\";", start)
    return "\"${script.substring(start, end)}]\"".parseAs<String>().parseAs()
}

fun MangaDto.toSManga(): SManga = SManga.create().apply {
    title = name
    url = "/manga/$slug"
    thumbnail_url = cardImage
    author = this@toSManga.author.takeIf(String::isNotEmpty)
    genre = (listOf(genreName) + tags).filter(String::isNotEmpty).joinToString().takeIf(String::isNotEmpty)
    description = MarkdownDescription.Builder()
        .info(year)
        .description(this@toSManga.description)
        .build()
    initialized = true
}
