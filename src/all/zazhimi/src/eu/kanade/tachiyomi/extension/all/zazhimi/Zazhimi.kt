package eu.kanade.tachiyomi.extension.all.zazhimi

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.nio.charset.Charset

@Source
abstract class Zazhimi : KeiSource() {

    private val domain get() = baseUrl.toHttpUrl().topPrivateDomain()

    private val apiUrl get() = "https://android2026.$domain/api"

    private val thumbnailBaseUrl get() = "https://img2020.$domain/aazzmpic-l"

    override val supportsLatest = false

    override val supportsFilterFetching = true

    override fun Headers.Builder.configureHeaders() = set("User-Agent", "ZaZhiMi_6.0.0")

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = listUrl("index.php", page).build()
        val mangas = client.get(url, Fetch.XHR).parseAs<IndexResponse>().magazines.map { it.toSManga(thumbnailBaseUrl) }
        return MangasPage(mangas, mangas.isNotEmpty())
    }

    override suspend fun getLatestMangaList(page: Int) = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isEmpty()) {
            listUrl("lists.php", page)
                .addQueryParameter("c", filters.firstInstance<CategoryFilter>().value)
                .addQueryParameter("m", filters.firstInstanceOrNull<BrandFilter>()?.value.orEmpty())
                .build()
        } else {
            listUrl("search.php", page)
                // search.php errors on an apostrophe; _ matches any one character
                .addEncodedQueryParameter("k", query.replace('\'', '_').encodeGbk())
                .build()
        }
        val mangas = client.get(url, Fetch.XHR).parseAs<MagazineResponse>().magazine.map { it.toSManga(thumbnailBaseUrl) }
        return MangasPage(mangas, mangas.isNotEmpty())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val item = client.get(apiUrl + manga.url, Fetch.XHR).parseAs<ShowResponse>().content.firstOrNull()
            ?: throw Exception("内容解析为空！")
        val details = SManga(
            url = manga.url,
            title = item.magName,
            thumbnailUrl = item.magPic,
            author = item.typeName,
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
        // a chapter named after the issue shows blank in Mihon
        val chapter = SChapter(url = manga.url, name = "全本", chapterNumber = 1F)
        return SMangaUpdate(details, listOf(chapter))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = null

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(apiUrl + chapter.url, Fetch.XHR)
        .parseAs<ShowResponse>().content.mapIndexed { i, it -> it.toPage(i) }

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        CATEGORIES.map { (_, category) ->
            async {
                // every page carries the category's full brand list
                val url = listUrl("lists.php", page = 1, size = 1).addQueryParameter("c", category).build()
                client.get(url, Fetch.XHR).parseAs<BrandResponse>().brand
            }
        }.awaitAll().flatten().distinctBy { it.magId }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            Filter.Header("筛选条件（搜索关键字时无效）"),
            CategoryFilter(),
            data?.parseAs<List<BrandItem>>()?.let { brands -> BrandFilter(brands.map { it.magName to it.magId }) },
        ),
    )

    private fun listUrl(path: String, page: Int, size: Int = 20): HttpUrl.Builder = "$apiUrl/$path".toHttpUrl().newBuilder()
        .addQueryParameter("p", page.toString())
        .addQueryParameter("s", size.toString())

    // Percent-encoded GBK, the only keyword encoding search.php matches
    private fun String.encodeGbk() = toByteArray(GBK).toHexString(PERCENT_HEX)

    companion object {
        private val GBK = Charset.forName("GBK")
        private val PERCENT_HEX = HexFormat {
            upperCase = true
            bytes.bytePrefix = "%"
        }
    }
}
