package eu.kanade.tachiyomi.extension.es.mangatv

import android.util.Base64
import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.unpacker.Unpacker
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class MangaTV : MangaThemesia() {
    override val mangaUrlDirectory = "/lista"
    override val datePattern = "yyyy-MM-dd"

    override val seriesDescriptionSelector = "b:contains(Sinopsis) + span"
    override fun chapterListSelector() = "#chapterlist ul.clstyle li:has(.dt a)"

    override fun pageListParse(document: Document): List<Page> {
        val unpackedScript = document.selectFirst("script:containsData(eval)")!!.data()
            .let(Unpacker::unpack)

        READER_BLOB_REGEX.find(unpackedScript)?.destructured?.toList()?.get(0)
            ?.parseAs<ReaderBlob>()
            ?.let { return decryptReaderBlob(it).mapIndexed { i, url -> Page(i, imageUrl = url) } }

        val imageListJson = JSON_IMAGE_LIST_REGEX.find(unpackedScript)?.destructured?.toList()?.get(0).orEmpty()
        val imageList = runCatching {
            imageListJson.replace(TRAILING_COMMA_REGEX, "]").parseAs<List<String>>()
        }.getOrElse { emptyList() }
        return imageList.mapIndexed { i, url ->
            val decodedLink = String(Base64.decode(url, Base64.DEFAULT))
            Page(i, imageUrl = "https:$decodedLink")
        }
    }

    private fun decryptReaderBlob(blob: ReaderBlob): List<String> {
        val cipher = aesGcm(Base64.decode(blob.k, Base64.DEFAULT), Base64.decode(blob.iv, Base64.DEFAULT))
        val plaintext = Base64.decode(blob.c, Base64.DEFAULT).aesDecrypt(cipher).decodeToString()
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
        val TRAILING_COMMA_REGEX = """,\s+]""".toRegex()
        val READER_BLOB_REGEX = """ReaderBlob\.start\((\{.+?\})\)""".toRegex()
    }
}

@Serializable
class ReaderBlob {
    val k: String = ""
    val iv: String = ""
    val c: String = ""
}

@Serializable
class ReaderImages {
    val p: List<String> = emptyList()

    // Positions to skip in p
    val s: List<Int>? = null
}
