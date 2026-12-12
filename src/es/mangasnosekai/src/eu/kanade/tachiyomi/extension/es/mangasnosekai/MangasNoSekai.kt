package eu.kanade.tachiyomi.extension.es.mangasnosekai

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.lib.synchrony.Deobfuscator
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.model.SChapter
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MangasNoSekai : MadaraNoAjax() {
    override val supportsPostId = false
    override val chapterDateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.forLanguageTag("es"))

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3, 1.seconds) {
        it.host == baseUrl.toHttpUrl().host
    }

    override fun archiveSelector() = "div.page-listing-item > div.row > div"
    override fun nextPageSelector() = "a.next.page-numbers"
    override val archiveUrlSelector = "a[href]"

    override val mangaDetailsSelectorTitle = "div.thumble-container p.titleMangaSingle"
    override val mangaDetailsSelectorThumbnail = "div.thumble-container img.img-responsive"
    override val mangaDetailsSelectorDescription = "#section-sinopsis > section > p"
    override val mangaDetailsSelectorStatus = "button.titleMangaSingle"
    override val mangaDetailsSelectorAuthor = "#section-sinopsis div.d-flex:has(div:contains(Autor)) p a"
    override val mangaDetailsSelectorGenre = "#section-sinopsis div.d-flex:has(div:contains(Generos)) p a"
    override val altNameSelector = "#section-sinopsis div.d-flex:has(div:contains(Otros nombres)) p"

    override fun archiveTitle(element: Element, link: Element) = link.attrOrNull("title")!!

    override fun parseDetails(document: Document, id: String, preserveUrl: String?) = super.parseDetails(document, id, preserveUrl).apply {
        title = document.select("script[type=application/ld+json]")
            .map { it.data().parseAs<JsonObject>() }
            .first { it.getStringOrNull("@type") == "CreativeWorkSeries" }
            .getString("name")
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl${chapter.url}"

    private suspend fun getChapters(
        url: String,
        mangaId: String,
        page: Int,
        objects: List<Pair<String, String>>,
    ): ChapterWrapper {
        val form = FormBody.Builder()
            .add("mangaid", mangaId)
            .add("page", page.toString())

        objects.forEach { (key, value) ->
            form.add(key, value)
        }

        return client.post(baseUrl.toHttpUrl().resolve(url)!!, xhrHeaders, Fetch.XHR, form.build()).parseAs<ChapterWrapper>()
    }

    override suspend fun fetchChapters(
        mangaPath: String,
        id: String,
        mangaPage: Document?,
    ): List<SChapter> {
        val coreScript = mangaPage!!.selectFirst("script#wp-manga-js")!!.attr("abs:src")
        val coreScriptBody = Deobfuscator.deobfuscateScript(client.get(coreScript, Fetch.SCRIPT).body.string())
            ?: throw Exception("No se pudo deobfuscar el script")

        val regexCapture = ACTION_REGEX.find(coreScriptBody)?.groupValues
        val url = regexCapture?.get(1) ?: throw Exception("No se pudo obtener la url del capítulo")
        val data = regexCapture.getOrNull(2)?.trim() ?: throw Exception("No se pudo obtener la data del capítulo")

        val objects = OBJECTS_REGEX.findAll(data)
            .mapNotNull { matchResult ->
                val key = matchResult.groupValues[1]
                val value = matchResult.groupValues.getOrNull(2)
                if (!value.isNullOrEmpty()) key to value else null
            }.toList()

        val mangaId = mangaPage.mangaId()!!
        val first = getChapters(url, mangaId, 1, objects)
        val rest = coroutineScope {
            (2..first.totalPages).map { page -> async { getChapters(url, mangaId, page, objects) } }.awaitAll()
        }
        return (listOf(first) + rest).flatMap { page -> page.chapters.map { it.toSChapter() } }
    }

    private fun Chapter.toSChapter(): SChapter {
        val dateElement = Jsoup.parseBodyFragment(date)
        return SChapter(
            url = baseUrl.toHttpUrl().resolve(url)!!.encodedPath.removeSuffix("/"),
            name = if (nameExtend.isEmpty()) name else "$name - $nameExtend",
            chapterNumber = number.toFloat(),
            dateUpload = parseChapterDate(dateElement.selectFirst("a.c-new-tag")?.attrOrNull("title") ?: dateElement.wholeText()),
        )
    }

    override val supportsFilterFetching = false

    override suspend fun fetchChapterDocument(chapterUrl: String) = super.fetchChapterDocument(chapterUrl.trimEnd('/') + "/")

    companion object {
        private val ACTION_REGEX = """function\s+.*?[\s\S]*?\.ajax;?[\s\S]*?(?:'?url'?:\s*'([^']*)')(?:[\s\S]*?'?data'?:\s*\{([^}]*)\})?""".toRegex()
        private val OBJECTS_REGEX = """\s*'?(\w+)'?\s*:\s*(?:(?:'([^']*)'|([^,\r\n]+))\s*,?\s*)""".toRegex()
    }
}
