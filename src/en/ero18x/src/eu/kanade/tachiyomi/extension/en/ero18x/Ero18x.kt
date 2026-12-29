package eu.kanade.tachiyomi.extension.en.ero18x

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.answerWebShield
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.model.MangasPage
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

@Source
abstract class Ero18x : MadaraNoAjax() {
    override val archivePathFromHome = true
    override val mangaDetailsSelectorDescription = "div.post-content_item:contains(Summary) div.summary-container"
    override val pageListParseSelector = ".reading-content img.wp-manga-chapter-img"
    override val titleHasTypeSuffix = true
    override val chapterDatesWithoutYear = true

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield(intl["webshield_error"]) { client }
        .answerReaderChecks()

    // The site's search page redirects every query to the home page; its live search still answers
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return super.getSearchMangaList(page, query, filters)
        val ajaxUrl = "$baseUrl/wp-admin/admin-ajax.php".toHttpUrl()
        // The site's own page script fetches this cookie before any POST to admin-ajax
        if (client.cookieJar.loadForRequest(ajaxUrl).none { it.name == "mpo_jsok" }) {
            client.get(ajaxUrl.newBuilder().addQueryParameter("action", "mpo_jsok").build(), Fetch.XHR).close()
        }
        val body = FormBody.Builder()
            .add("action", "wp-manga-search-manga")
            .add("title", query)
            .build()
        val results = client.post(ajaxUrl, xhrHeaders, Fetch.XHR, body).parseAs<LiveSearchDto>()
        val mangas = coroutineScope {
            results.data.mapNotNull { it.url }.map { url -> async { getMangaByUrl(url.toHttpUrl()) } }.awaitAll()
        }
        return MangasPage(mangas.filterNotNull(), false)
    }

    override suspend fun fetchChapterDocument(chapterUrl: String): Document = renderChapterDocument(chapterUrl)
}
