package eu.kanade.tachiyomi.extension.ru.rutoki

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Rutoki : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addCookie("age_confirmed" to "1")

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page > 1) return MangasPage(emptyList(), hasNextPage = false)

        val document = client.get("$baseUrl/", Fetch.DOCUMENT).asJsoup()
        return MangasPage(RutokiParsers.parsePopular(document), hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        if (page == 1) {
            val document = client.get("$baseUrl/", Fetch.DOCUMENT).asJsoup()
            val mangas = RutokiParsers.parseLatest(document)
            return MangasPage(mangas, hasNextPage = true)
        }

        val offset = (page - 1) * LATEST_PAGE_SIZE
        val mangas = runWebView<List<SManga>>(timeout = LATEST_TIMEOUT) {
            userAgent = headers["User-Agent"].orEmpty()
            loadUrl("$baseUrl/")
            poll(POLL_INTERVAL) {
                evaluateJs("document.querySelectorAll('.c-c-m-lu-manga').length") { countOutput ->
                    val n = countOutput.toIntOrNull() ?: 0
                    if (n >= offset + LATEST_PAGE_SIZE) {
                        evaluateJs(
                            """
                            (() => {
                              const entries = Array.from(document.querySelectorAll('.c-c-m-lu-manga'));
                              return entries.slice($offset, ${offset + LATEST_PAGE_SIZE}).map(el => {
                                const link = el.querySelector('.c-c-m-lu-m-i-name a');
                                const img = el.querySelector('.c-c-m-lu-m-image img');
                                return { url: link?.href, src: img?.src, title: link?.textContent?.trim() || '' };
                              }).filter(e => e.url && e.title);
                            })()
                            """.trimIndent(),
                        ) { extractOutput ->
                            val list = extractOutput.toJsonListOrNull<SearchResultDto>()
                            resolve(list?.map { it.toSManga() } ?: emptyList())
                        }
                    }
                }
            }
        }

        return MangasPage(mangas, hasNextPage = mangas.size == LATEST_PAGE_SIZE)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (page > 1) return MangasPage(emptyList(), hasNextPage = false)
        if (query.isBlank()) return getPopularMangaList(page)

        val results = runWebView<List<SearchResultDto>>(timeout = SEARCH_TIMEOUT) {
            userAgent = headers["User-Agent"].orEmpty()
            poll(POLL_INTERVAL) {
                evaluateJs(searchScript(query)) { output ->
                    val list = output.toJsonListOrNull<SearchResultDto>()
                    if (list != null) resolve(list)
                }
            }
            loadUrl("$baseUrl/")
        }

        return MangasPage(
            results.map { it.toSManga() },
            hasNextPage = false,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.getOrNull(0) != "manga") return null

        val mangaSlug = url.pathSegments.getOrNull(1)?.removeChapterSuffix() ?: return null
        val manga = SManga.create().apply {
            this.url = "/manga/$mangaSlug"
        }

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        val updatedManga = RutokiParsers.parseMangaDetails(document, manga.url)
        val updatedChapters = RutokiParsers.parseChapterList(document)

        return SMangaUpdate(
            manga = if (fetchDetails) updatedManga else manga,
            chapters = if (fetchChapters) updatedChapters else chapters,
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = "$baseUrl${chapter.url}"
        val imageUrls = runWebView<List<String>>(timeout = PAGES_TIMEOUT) {
            userAgent = headers["User-Agent"].orEmpty()
            poll(POLL_INTERVAL) {
                evaluateJs(PAGE_LIST_SCRIPT) { output ->
                    val list = output.toJsonListOrNull<String>()
                    if (!list.isNullOrEmpty()) resolve(list)
                }
            }
            loadUrl(chapterUrl)
        }

        return imageUrls.distinct().mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    private fun SearchResultDto.toSManga() = SManga.create().apply {
        setUrlWithoutDomain(this@toSManga.url)
        title = this@toSManga.title
        thumbnailUrl = this@toSManga.src?.takeIf { it.isNotBlank() }
    }

    private fun searchScript(query: String): String {
        val escapedQuery = JsonPrimitive(query).toString()
        return """
            (() => {
              const input = document.querySelector('#sp-m-l-c-l-input');
              const results = document.querySelector('#sp-m-l-c-results');
              if (!input || !results) return null;
              if (input.dataset.rutokiQuerySet !== '1') {
                input.value = $escapedQuery;
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dataset.rutokiQuerySet = '1';
              }
              const anchors = Array.from(results.querySelectorAll('a'));
              if (anchors.length > 0) {
                return anchors.map((a) => ({
                  url: a.href,
                  src: a.querySelector('img') ? a.querySelector('img').src : null,
                  title: (a.querySelector('span') && a.querySelector('span').textContent) || a.getAttribute('title') || ''
                })).filter((a) => a.url && a.title);
              }
              if (results.classList.contains('nothing-found')) return [];
              return null;
            })()
        """.trimIndent()
    }

    private inline fun <reified T> String?.toJsonListOrNull(): List<T>? {
        val raw = this?.trim().takeIf { !it.isNullOrBlank() && it != "null" && it != "undefined" } ?: return null
        return runCatching { raw.parseAs<List<T>>() }.getOrNull()
    }

    companion object {
        private val SEARCH_TIMEOUT = 15.seconds
        private val PAGES_TIMEOUT = 30.seconds
        private val LATEST_TIMEOUT = 30.seconds
        private val LATEST_PAGE_SIZE = 80
        private val POLL_INTERVAL = 500.milliseconds

        private val PAGE_LIST_SCRIPT = """
            (() => {
              const pages = Array.from(document.querySelectorAll('#pages > .page > img.page-image'));
              const images = pages
                .map((img) => img.currentSrc || img.src)
                .filter((src) => src && (src.startsWith('http://') || src.startsWith('https://')));
              const bottom = document.querySelector('#pixel-last');
              const scrollHeight = Math.max(document.body.scrollHeight, document.documentElement.scrollHeight);
              if (window.scrollY + window.innerHeight < scrollHeight - 8) {
                window.scrollTo(0, scrollHeight);
                return null;
              }
              if (bottom && bottom.getBoundingClientRect().top > window.innerHeight) {
                window.scrollTo(0, scrollHeight);
                return null;
              }
              return images.length > 0 ? Array.from(new Set(images)) : null;
            })()
        """.trimIndent()
    }
}

@Serializable
class SearchResultDto(
    val url: String,
    val src: String? = null,
    val title: String,
)
