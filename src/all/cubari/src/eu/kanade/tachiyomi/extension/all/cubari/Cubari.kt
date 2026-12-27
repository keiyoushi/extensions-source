package eu.kanade.tachiyomi.extension.all.cubari

import android.os.Build
import android.util.Base64
import eu.kanade.tachiyomi.AppInfo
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
import keiyoushi.utils.array
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import kotlinx.serialization.json.JsonArray
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Cubari : KeiSource() {

    override fun Headers.Builder.configureHeaders() = set(
        "User-Agent",
        "(Android ${Build.VERSION.RELEASE}; " +
            "${Build.MANUFACTURER} ${Build.MODEL}) " +
            "Tachiyomi/${AppInfo.getVersionName()} ${Build.ID} " +
            "Keiyoushi",
    )

    // History and pins only exist in the site's remoteStorage cache, reachable through its own JS
    private suspend fun fetchHistory(): List<HistoryEntryDto> = runWebView<String>(WEBVIEW_TIMEOUT) {
        userAgent = headers["User-Agent"]!!
        webMessageBridge("android", setOf(baseUrl)) { resolve(it) }
        onPageFinished {
            evaluateJs(
                "Promise.all([globalHistoryHandler.getAllPinnedSeries(), globalHistoryHandler.getAllUnpinnedSeries()])" +
                    ".then(e => android.postMessage(JSON.stringify(e.flat())))",
            )
        }
        loadUrl("$baseUrl/")
    }.parseAs()

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(fetchHistory().filter { it.pinned }.map { it.toSManga() }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(fetchHistory().filterNot { it.pinned }.map { it.toSManga() }, false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        // legacy cubari:source/slug format
        if (query.startsWith("cubari:")) {
            val (source, slug) = query.substringAfter("cubari:").split("/", limit = 2)
            return MangasPage(listOf(fetchManga(source, slug)), false)
        }

        val mangas = fetchHistory().filter { it.matches(query.trim()) }.map { it.toSManga() }
        require(mangas.isNotEmpty()) { "Please enter a valid Cubari URL" }

        return MangasPage(mangas, false)
    }

    private suspend fun fetchSeries(url: String): SeriesDto {
        val (source, slug) = parseSeriesPath(url)!!
        return fetchSeries(source, slug)
    }

    private suspend fun fetchSeries(source: String, slug: String): SeriesDto = client.get("$baseUrl/read/api/$source/series/$slug/", Fetch.XHR).parseAs()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = fetchSeries(manga.url)

        return SMangaUpdate(series.toSManga(manga.url), series.toSChapters(manga.url))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val images = if (chapter.url.contains("/chapter/")) {
            client.get(getChapterUrl(chapter), Fetch.XHR).parseAs<JsonArray>()
        } else {
            val (chapterKey, groupKey) = chapter.url.split("/").takeLast(2)
            fetchSeries(chapter.url).chapters[chapterKey]!!.groups[groupKey]!!.array
        }

        return images.mapIndexed { index, image -> Page(index, imageUrl = image.pageSrc()) }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val (source, slug) = parseUrl(url) ?: return null
        return fetchManga(source, slug)
    }

    private suspend fun fetchManga(source: String, slug: String): SManga {
        val series = fetchSeries(source, slug)
        // Only tag for recently read on search; a failed tag shouldn't fail the search
        runCatching { tagHistory(source, slug) }

        return series.toSManga("/read/$source/$slug").apply { initialized = true }
    }

    // The series page adds itself to the site's history. tag() is re-run so that
    // history-ready fires after our listener is attached.
    private suspend fun tagHistory(source: String, slug: String) = runWebView<Unit>(WEBVIEW_TIMEOUT) {
        userAgent = headers["User-Agent"]!!
        webMessageBridge("android", setOf(baseUrl)) { resolve(Unit) }
        onPageFinished {
            evaluateJs("window.addEventListener('history-ready', () => android.postMessage(''), { once: true }); tag();")
        }
        loadUrl("$baseUrl/read/$source/$slug/")
    }

    // Cubari's name for the source and the series' slug on it
    private fun parseUrl(url: HttpUrl): Pair<String, String>? = when {
        url.isOn(baseUrl.toHttpUrl().host) -> parseSeriesPath(url.encodedPath)
        url.isOn("githubusercontent.com") -> "gist" to gistSlug(url)
        else -> parseGalleryLink(url)
    }

    private fun HttpUrl.isOn(domain: String) = host == domain || host.endsWith(".$domain")

    private fun parseSeriesPath(path: String): Pair<String, String>? = SERIES_PATH.find(path)?.destructured?.let { (source, slug) -> source to slug }

    private fun parseGalleryLink(url: HttpUrl): Pair<String, String>? {
        val link = url.host + url.encodedPath
        return GALLERY_LINKS.firstNotNullOfOrNull { (source, pattern) ->
            pattern.find(link)?.destructured?.let { (id) -> source to id }
        }
    }

    private fun gistSlug(url: HttpUrl): String {
        val location = url.host.substringBefore(".")
        return Base64.encodeToString(
            "$location${url.encodedPath}".encodeToByteArray(),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
    }
}

private val WEBVIEW_TIMEOUT = 10.seconds

// /read/<source>/<slug>, on the site and at the start of stored urls
private val SERIES_PATH = Regex("""^/[^/]+/([^/]+)/([^/]+)""")

// By Cubari's name for the source; each host also needs a deeplink in build.gradle.kts
private val GALLERY_LINKS = mapOf(
    "imgur" to Regex("""^(?:.+\.)?imgur\.com/(?:a|gallery)/([^/]+)"""),
    "reddit" to Regex("""^(?:.+\.)?reddit\.com/gallery/([^/]+)"""),
    "imgchest" to Regex("""^(?:.+\.)?imgchest\.com/p/([^/]+)"""),
    "catbox" to Regex("""^(?:.+\.)?catbox\.moe/c/([^/]+)"""),
)
