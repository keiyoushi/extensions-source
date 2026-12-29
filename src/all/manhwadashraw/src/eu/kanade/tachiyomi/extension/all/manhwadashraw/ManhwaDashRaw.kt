package eu.kanade.tachiyomi.extension.all.manhwadashraw

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.answerWebShield
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.text.Normalizer

@Source
abstract class ManhwaDashRaw : MadaraNoAjax() {
    override val mangaDetailsSelectorStatus = "div.post-content_item:contains(Status) > div.summary-content"
    override val mangaDetailsSelectorDescription = "div.post-content_item:contains(Summary) div.summary-container"
    override val pageListParseSelector = ".reading-content img.wp-manga-chapter-img"
    override val titleHasTypeSuffix = true
    override val chapterDatesWithoutYear = true
    override val archivePathFromHome = true

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield(intl["webshield_error"]) { client }
        .answerReaderChecks()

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

    override suspend fun fetchChapterDocument(chapterUrl: String): Document = renderChapterDocument(chapterUrl)

    // Same transformation as the site's own search form script.
    private fun String.toSearchSlug() = Normalizer.normalize(lowercase().trim(), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .replace(NON_SLUG_CHARS, "-")
        .trim('-')

    companion object {
        private val DIACRITICS = Regex("""[\u0300-\u036f]""")
        private val NON_SLUG_CHARS = Regex("[^a-z0-9]+")
    }
}
