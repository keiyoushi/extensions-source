package eu.kanade.tachiyomi.extension.id.maidmanga

import eu.kanade.tachiyomi.multisrc.zmanga.OrderByFilter
import eu.kanade.tachiyomi.multisrc.zmanga.ZManga
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.source.model.MangasPage
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MaidManga : ZManga() {
    override val dateFormatter = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.forLanguageTag("id"))

    override val hasProjectPage = true

    private val baseHost by lazy { baseUrl.toHttpUrl().host }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = connectTimeout(1.minutes)
        .readTimeout(2.minutes)
        .callTimeout(2.minutes)
        .rateLimit(1, 2.seconds) { it.host == baseHost }

    // The site returns no results when the "order" parameter is missing, which happens on searches without filters
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = super.getSearchMangaList(page, query, filters.ifEmpty { FilterList(OrderByFilter()) })
}
