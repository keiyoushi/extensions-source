package eu.kanade.tachiyomi.extension.all.manhwadashraw

import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.IOException
import java.text.Normalizer
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException

@Source
abstract class ManhwaDashRaw : MadaraNoAjax() {
    override val mangaDetailsSelectorStatus = "div.post-content_item:contains(Status) > div.summary-content"
    override val mangaDetailsSelectorDescription = "div.post-content_item:contains(Summary) div.summary-container"
    override val pageListParseSelector = ".reading-content img.wp-manga-chapter-img"

    private var searchToken: String? = null

    // The site answers WordPress search (?s=) with HTTP 410 and serves results from
    // /search/<token>/<slug>/ instead, the token coming from the homepage search form.
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return super.getSearchMangaList(page, query, filters)

        val slug = query.toSearchSlug()
        if (slug.isEmpty()) return MangasPage(emptyList(), false)

        val token = searchToken?.takeIf { page > 1 }
            ?: client.get(baseUrl, Fetch.DOCUMENT).asJsoup().selectFirst("input[name=mbk_token]")!!.attr("value").also { searchToken = it }

        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("search/$token/$slug/")
            if (page > 1) addPathSegments("page/$page/")
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseArchive(document), document.selectFirst(nextPageSelector()) != null)
    }

    override fun parseDetails(document: Document, id: String, preserveUrl: String?) = super.parseDetails(document, id, preserveUrl).apply {
        title = title.replace(TYPE_SUFFIX, "")
    }

    // Dates are shown as MM/dd without a year, the newest chapters as "Newly Published!"
    override fun parseChapterDate(date: String?): Long {
        val today = LocalDate.now(ZoneOffset.UTC)
        if (date == "Newly Published!") return today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val match = date?.let(MONTH_DAY::matchEntire) ?: return super.parseChapterDate(date)
        val day = runCatching { MonthDay.of(match.groupValues[1].toInt(), match.groupValues[2].toInt()) }.getOrNull() ?: return 0L
        return day.atYear(today.year)
            .let { if (it.isAfter(today)) it.minusYears(1) else it }
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    override suspend fun fetchChapterDocument(chapterUrl: String): Document {
        val html = client.get(chapterUrl, Fetch.DOCUMENT).body.string()
        val rendered = try {
            runWebView<String> {
                interceptRequest { WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) }
                var lastCount = 0
                poll {
                    evaluateJs("document.querySelectorAll('$pageListParseSelector').length") { result ->
                        val count = result.toInt()
                        if (count > 0 && count == lastCount) {
                            evaluateJs("document.documentElement.outerHTML") { resolve(it.parseAs()) }
                        }
                        lastCount = count
                    }
                }
                loadData(chapterUrl, html)
            }
        } catch (_: WebViewTimeoutException) {
            throw IOException("Pages not found, open the chapter in WebView to check it")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw IOException(e.message, e)
        }
        return rendered.asJsoup(chapterUrl)
    }

    // Same transformation as the site's own search form script.
    private fun String.toSearchSlug() = Normalizer.normalize(lowercase().trim(), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .replace(NON_SLUG_CHARS, "-")
        .trim('-')

    companion object {
        private val DIACRITICS = Regex("""[\u0300-\u036f]""")
        private val NON_SLUG_CHARS = Regex("[^a-z0-9]+")
        private val MONTH_DAY = Regex("""(\d{2})/(\d{2})""")
        private val TYPE_SUFFIX = Regex("""\s*>>\s*\S+$""")
    }
}
