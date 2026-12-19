package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import android.net.http.HttpEngine
import android.os.Build
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

@Source
abstract class PdfToshokan : KeiSource() {

    private val store by lazy { VolumeStore(applicationContext.cacheDir.resolve("source_$id/volumes")) }
    private val documents by lazy { BrowserDocument(baseUrl, headers["User-Agent"]!!) }

    private val opener by lazy {
        VolumeOpener(
            store,
            VolumeDecoder(baseUrl, headers["User-Agent"]!!),
            client.newBuilder().callTimeout(30, TimeUnit.MINUTES).build(),
            headers,
            baseUrl,
        )
    }

    private val baseHost get() = baseUrl.toHttpUrl().host

    override fun Headers.Builder.configureHeaders(): Headers.Builder = apply {
        if (Build.VERSION.SDK_INT >= 34) {
            // The app's default UA can be newer than the system Cronet used for these requests.
            set("User-Agent", chromiumUserAgent(get("User-Agent")!!, HttpEngine.getVersionString()))
        }
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = this
        .rateLimit(2, interval = 500.milliseconds) { it.host == baseHost }
        .rateLimit(3, period = 1.minutes) { it.host.endsWith(".$baseHost") }
        // Cached image requests must be intercepted before initializing Cronet.
        .addInterceptor(PageInterceptor(store, baseHost) { opener.restore(it) })
        .cronet()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getListing(listOf("popular"), page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getListing(emptyList(), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val keyword = query.replace(SPACES_REGEX, " ").trim()
        if (keyword.isNotEmpty()) {
            if (keyword.length !in 2..20) throw IllegalArgumentException("検索語は2〜20文字で入力してください")
            return getListing(listOf("search", keyword), page)
        }

        val category = filters.firstInstanceOrNull<CategoryFilter>()?.toUriPart().orEmpty()
        return if (category.isNotEmpty()) {
            getListing(listOf("category") + category.split("/"), page)
        } else {
            val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "popular"
            getListing(listOfNotNull(sort.ifEmpty { null }), page)
        }
    }

    private suspend fun getListing(path: List<String>, page: Int): MangasPage {
        val url = listingUrl(baseUrl, path, page)
        val document = loadPage(url.toString())
        return MangasPage(document.parseListing(), document.hasPageAfter(page))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseHost) return null
        val id = mangaIdOf(url.encodedPath) ?: return null
        return loadPage(titleUrl(id)).parseDetails(id).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = titleUrl(manga.url)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = loadPage(getMangaUrl(manga))
        val chapterList = document.volumeLabels().map { label ->
            val number = label.toFloatOrNull()
            SChapter(
                url = "${manga.url}/$label",
                name = if (number != null) "第${label}巻" else label,
                chapterNumber = number ?: -1f,
            )
        }.reversed()
        return SMangaUpdate(document.parseDetails(manga.url), chapterList)
    }

    override fun getChapterUrl(chapter: SChapter): String = titleUrl(chapter.url.substringBefore("/"))

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = opener.open(getChapterUrl(chapter), chapter.url.substringAfter("/"))
        return pages.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("キーワード検索時はフィルターは無視されます"),
        Filter.Header("カテゴリー選択時は並び替えは無視されます"),
        SortFilter(),
        CategoryFilter(),
    )

    private fun titleUrl(id: String) = "$baseUrl/manga/$id"

    private suspend fun loadPage(url: String): Document = documents.read(url)

    private companion object {
        val SPACES_REGEX = Regex("""[\u3000\uFEFF\u00A0]""")
    }
}
