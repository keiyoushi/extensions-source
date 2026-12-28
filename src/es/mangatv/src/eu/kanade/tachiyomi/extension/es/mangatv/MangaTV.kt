package eu.kanade.tachiyomi.extension.es.mangatv

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.unpacker.Unpacker
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.io.encoding.Base64

@Source
abstract class MangaTV : MangaThemesia() {
    override val mangaUrlDirectory = "/lista"
    override val datePattern = "yyyy-MM-dd"

    // Without the chapter list, where the selectors of the theme match the chapter names
    override val seriesDetailsSelector = "div.bigcontent"
    override val seriesDescriptionSelector = "b:contains(Sinopsis) + span"
    override val seriesGenreSelector = "b:contains(Generos) + span a, .imptdt:contains(Demografia) a"
    override val seriesTypeSelector = ".imptdt:contains(Tipo) a"

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        altTitles = document.select("b:contains(Alternativos) + span a, b:contains(Sinonimos) + span a").eachText()
        rating = RATING_REGEX.find(document.selectFirst(".thumbook .rating")!!.text())?.let {
            SManga.Rating.of(it.groupValues[1].toDouble(), 5, it.groupValues[2].toInt())
        }
        extraInfo = document.select(".infox .fmed:not(:contains(no ha sido introducido))")
            .map { SManga.ExtraInfo(it.selectFirst("b")!!.text(), it.selectFirst("time")!!.text()) }
    }

    override fun String?.parseStatus() = when (this) {
        "Publicándose" -> SManga.Status.ONGOING
        "Finalizado" -> SManga.Status.COMPLETED
        "Cancelado" -> SManga.Status.CANCELLED
        "Pausado" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "leer") return super.getMangaByUrl(url)
        val chapter = client.get(url, Fetch.DOCUMENT).asJsoup()
        return super.getMangaByUrl(chapter.selectFirst(".ts-breadcrumb a[href*=/manga/]")!!.absUrl("href").toHttpUrl())
    }

    override fun chapterListSelector() = "#chapterlist ul.clstyle li:has(.dt a)"

    override fun chapterFromElement(element: Element): SChapter {
        // "Capítulo 40.50", then "<title> | <group>" or the group alone
        val (chapter, rest) = element.select(".chapternum").eachText()
        val group = rest.substringAfterLast(" | ")
        return SChapter(
            url = element.selectFirst(".dt a")!!.absUrl("href").toHttpUrl().encodedPath,
            name = "$chapter ${rest.removeSuffix(group).removeSuffix(" | ")}".trim(),
            number = element.attr("data-num").toDouble(),
            scanlators = listOf(group),
            dateUpload = dateFormat.tryParseDate(element.selectFirst(".chapterdate")!!.text()),
        )
    }

    override fun pageListParse(document: Document): List<Page> {
        val unpackedScript = document.selectFirst("script:containsData(eval)")!!.data()
            .let(Unpacker::unpack)

        READER_BLOB_REGEX.find(unpackedScript)?.groupValues?.get(1)?.parseAs<ReaderBlob>()
            ?.let { return decryptReaderBlob(it).mapIndexed { i, url -> Page(i, imageUrl = url) } }

        val imageList = JSON_IMAGE_LIST_REGEX.find(unpackedScript)!!.groupValues[1].replace(TRAILING_COMMA_REGEX, "]").parseAs<List<String>>()
        return imageList.mapIndexed { i, url ->
            val decodedLink = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(url).decodeToString()
            Page(i, imageUrl = "https:$decodedLink")
        }
    }

    private fun decryptReaderBlob(blob: ReaderBlob): List<String> {
        val cipher = aesGcm(Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(blob.k), Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(blob.iv))
        val plaintext = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(blob.c).aesDecrypt(cipher).decodeToString()
        val images = plaintext.parseAs<ReaderImages>()
        return images.p.filterIndexed { i, _ -> i !in images.s.orEmpty() }
    }

    override fun searchMangaUrl(page: Int, query: String, filters: FilterList) = "$baseUrl$mangaUrlDirectory".toHttpUrl().newBuilder().apply {
        addQueryParameter("s", query)
        addQueryParameter("page", page.toString())
        filters.forEach { filter ->
            when (filter) {
                is OrderByFilter -> addQueryParameter("order", filter.selectedValue())
                is DemographyFilter -> addQueryParameter("demografia", filter.selectedValue())
                is CheckBoxFilter -> filter.state.filter { it.state }.forEach { addQueryParameter(filter.parameter, it.name) }
                else -> {}
            }
        }
    }

    override fun searchMangaNextPageSelector() = "a[rel=next]"

    override val orderByFilterOptions = arrayOf(
        "Últimos" to "latest",
        "A-Z" to "title",
        "Z-A" to "titlereverse",
        "Populares" to "popular",
    )

    override suspend fun fetchFilterData() = client.get("$baseUrl$mangaUrlDirectory", Fetch.DOCUMENT).asJsoup()
        .select("input[name='genre[]']").eachAttr("value").filter(String::isNotEmpty).distinct().toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            OrderByFilter("Ordenar por", orderByFilterOptions),
            DemographyFilter(),
            CheckBoxFilter("Tipo", "tipos[]", types),
            data?.let { CheckBoxFilter("Género", "genre[]", it.parseAs()) },
        ),
    )

    companion object {
        private val RATING_REGEX = """([\d.]+)/5 \(([1-9]\d*) votos""".toRegex()
        private val TRAILING_COMMA_REGEX = """,\s+]""".toRegex()
        private val READER_BLOB_REGEX = """ReaderBlob\.start\((\{.+?\})\)""".toRegex()
    }
}

@Serializable
private class ReaderBlob(val k: String, val iv: String, val c: String)

@Serializable
private class ReaderImages(
    val p: List<String>,
    // Positions to skip in p
    val s: List<Int>?,
)
