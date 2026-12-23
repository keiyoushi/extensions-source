package eu.kanade.tachiyomi.extension.en.bakaloli

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.webviewpatch.webViewPatches
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class Bakaloli : KeiSource() {

    private val webViewPatches = webViewPatches(applicationContext) {
        stripRequestedWith()
        nativeWebApis(required = true)
    }

    init {
        // Before any WebView of the app launches the renderer they share
        CoroutineScope(Dispatchers.IO).launch { runCatching { webViewPatches.await() } }
    }

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(WebViewInterceptor(baseUrl, webViewPatches) { headers["User-Agent"]!! })

    // The whole site is one folder tree (an h5ai index): every series is a folder of the root
    override suspend fun getPopularMangaList(page: Int) = MangasPage(series().map { it.toSManga(baseUrl) }, false)

    override suspend fun getLatestMangaList(page: Int) = MangasPage(
        series().sortedByDescending { it.lastModified }.map { it.toSManga(baseUrl) },
        false,
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val mangas = series().map { it.toSManga(baseUrl) }.filter { it.title.contains(query.trim(), ignoreCase = true) }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val folder = url.encodedPathSegments.first().ifEmpty { return null }
        return list("/$folder/").firstOrNull()?.toSManga(baseUrl)
    }

    // A series folder lists its chapter folders; a oneshot folder holds its pages itself
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val items = list(manga.url)
        val folder = items.first()
        val chapterFolders = items.drop(1).filter { it.isFolder }
        val chapterList = if (chapterFolders.isEmpty()) {
            listOf(
                folder.toSChapter(baseUrl).apply {
                    name = ONESHOT
                    chapterNumber = 1f
                },
            )
        } else {
            // The site sorts them as text: 1, 10, 2
            chapterFolders.sortedByDescending { it.number(baseUrl) }.map { it.toSChapter(baseUrl) }
        }
        return SMangaUpdate(folder.toSManga(baseUrl), chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = list(chapter.url).drop(1)
        .filter { !it.isFolder && IMAGE_EXTENSIONS.any { extension -> it.href.endsWith(extension, ignoreCase = true) } }
        .sortedWith(compareBy({ it.number(baseUrl) }, { it.name(baseUrl) }))
        .mapIndexed { index, item -> Page(index, imageUrl = baseUrl + item.href) }

    private suspend fun series() = list("/").drop(1).filter { it.isFolder }

    // The first item is the folder itself, then its content
    private suspend fun list(href: String): List<ItemDto> {
        val body = ListRequestDto("get", ListItemsDto(href, 1)).toJsonRequestBody()
        return client.post("$baseUrl/?", Fetch.XHR, body).parseAs<ListDto>().items
    }

    companion object {
        private const val ONESHOT = "Oneshot"
        private val IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif")
    }
}
