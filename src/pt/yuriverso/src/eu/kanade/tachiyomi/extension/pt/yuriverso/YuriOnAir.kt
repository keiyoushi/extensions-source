package eu.kanade.tachiyomi.extension.pt.yuriverso

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class YuriOnAir : MadaraNoAjax() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))
    override val chapterMode = ChapterMode.MangaAjax
    override val genreDirectory = "manga-genero"
    override val archiveUrlSelector = ".post-title a:not(:has(.manga-title-badges))"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3, 1.seconds) { it.host.endsWith("staticflickr.com") }
        .rateLimit(1, 2.seconds) { !it.encodedPath.startsWith("/wp-content/uploads/") }
        .cronet()
        .addInterceptor(::flickrFallback)

    override fun getImageRequest(page: Page): Request {
        val rawUrl = page.imageUrl!!.trim().toHttpUrl()
        if (!rawUrl.host.endsWith("staticflickr.com")) {
            return super.getImageRequest(page)
        }

        // Flickr serves "_o" downsized; "_6k" returns the largest version it holds
        val path = rawUrl.encodedPath.replace(ORIGINAL_SIZE, "_6k.")

        return super.getImageRequest(page).newBuilder()
            .url(rawUrl.newBuilder().host("live.staticflickr.com").encodedPath(path).build())
            .header("Referer", "$baseUrl/")
            .build()
    }

    private fun flickrFallback(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 404 || !request.url.host.endsWith("staticflickr.com") || !request.url.encodedPath.contains("_6k.")) {
            return response
        }
        response.close()
        val path = request.url.encodedPath.replace("_6k.", "_o.")
        return chain.proceed(request.newBuilder().url(request.url.newBuilder().encodedPath(path).build()).build())
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreRoute>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter(intl["order_by_filter_title"], orderByFilterOptions))
                add(TextFilter(intl["author_filter_title"], "wp-manga-author"))
                add(TextFilter(intl["artist_filter_title"], "wp-manga-artist"))
                add(TextFilter(intl["year_filter_title"], "wp-manga-release"))
                add(StatusFilter(intl["status_filter_title"], statusFilterOptions))
                add(AdultFilter(intl["adult_content_filter_title"], adultFilterOptions))
                if (genres.isNotEmpty()) {
                    add(GenreConditionFilter(intl["genre_condition_filter_title"], genreConditionFilterOptions))
                    add(GenreFilter(intl["genre_filter_title"], genres.map { it.name to it.slug }))
                }
            },
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var sort = filters.firstInstanceOrNull<SortFilter>()?.value().orEmpty()
        if (query.isBlank() && !filters.narrows()) return archivePage(page, sort)
        // The AJAX query cannot reproduce the site's trending order
        if (sort == "trending") sort = "views"

        // The HTML advanced search has no post ids, this endpoint does
        val body = FormBody.Builder().apply {
            add("action", "madara_load_more")
            add("page", (page - 1).toString())
            add("template", "wp-manga/content/content-archive")
            add("vars[paged]", "1")
            add("vars[template]", "archive")
            add("vars[posts_per_page]", SEARCH_PAGE_SIZE.toString())
            add("vars[post_type]", "wp-manga")
            add("vars[post_status]", "publish")
            add("vars[manga_archives_item_layout]", "big_thumbnail")
            if (query.isNotBlank()) add("vars[s]", query)
            addSort(sort)
            addFilters(filters)
        }.build()
        val document = client.post("$baseUrl/wp-admin/admin-ajax.php", xhrHeaders, Fetch.XHR, body).asJsoup()
        val mangas = parseArchive(document)
        return MangasPage(mangas, mangas.size == SEARCH_PAGE_SIZE)
    }

    companion object {
        private const val SEARCH_PAGE_SIZE = 12
        private val ORIGINAL_SIZE = Regex("_o\\.(?=[a-z]+$)")
    }
}
