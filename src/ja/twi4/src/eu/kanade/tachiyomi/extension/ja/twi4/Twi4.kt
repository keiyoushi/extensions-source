package eu.kanade.tachiyomi.extension.ja.twi4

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
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class Twi4 : KeiSource() {
    override val supportsLatest = false

    companion object {
        private val TITLE_REGEX = Regex("『(.+)』.+ \\| ツイ４ \\| 最前線")
        private val CHAPTER_REGEX = Regex(".+『(.+)』 #(\\d+)")
    }

    private val hostRoot get() = baseUrl.toHttpUrl().let { "${it.scheme}://${it.host}" }

    // Both latest and popular only lists 4 manga in total
    // As the full catalog is consists of less than 50 manga, it is not worth implementing
    // We'll just list all manga in the catalog instead
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val doc = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        // Manga that are recently updated don't show up on the full catalog
        // So we'll need to parse the recent updates section as well
        val mangas = doc.select("#lineup_recent > div > section, #lineup > div > section:not(.zadankai):not([id])")

        val ret = mangas.mapNotNull { manga ->
            val a = manga.selectFirst("div.hgroup > h3 > a") ?: return@mapNotNull null
            SManga.create().apply {
                thumbnailUrl = manga.selectFirst("div.figgroup > figure > a > img")?.attr("abs:src")
                setUrlWithoutDomain(a.attr("abs:href"))
                title = a.text()
                author = manga.selectFirst("div.hgroup > p")?.text()
                status = if (manga.selectFirst("ul > li:last-child > em.is-completed") == null) {
                    SManga.Status.ONGOING
                } else {
                    SManga.Status.COMPLETED
                }
            }
        }
        return MangasPage(ret, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // There is no search functionality in the site
    // It is possible to implement something rudimentary for search to function
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val mp = getPopularMangaList(page)
        return mp.copy(
            mangas = mp.mangas.filter {
                it.title.contains(query, true)
            },
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.getOrNull(2) ?: return null
        // Explicitly ignore anything that ends with .html or starts with zadankai
        // These will include the completed manga page, about page and zadankai submissions
        // For reasons to exclude zadankai, see getPopularMangaList()

        // There will still be some urls that would accidentally activate the intent (like the news page),
        // but there's no way to avoid it.
        if (slug.endsWith("html") || slug.startsWith("zadankai") || slug.startsWith("others")) {
            return null
        }

        val searchUrl = "$baseUrl/$slug/"
        return mangaDetailsParse(client.get(searchUrl, Fetch.DOCUMENT).asJsoup()).apply {
            setUrlWithoutDomain(searchUrl)
        }
    }

    override fun getMangaUrl(manga: SManga): String = hostRoot + manga.url

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(hostRoot + manga.url, Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            // While the status can be obtained at the home page, there is no such info at the details page
            manga = {
                val details = mangaDetailsParse(document)
                details.apply {
                    status = if (fetchDetails) {
                        parseStatus(client.get(baseUrl, Fetch.DOCUMENT).asJsoup(), manga.url)
                    } else {
                        manga.status
                    }
                }
            },
            chapters = { chapterListParse(document) },
        )
    }

    private fun parseStatus(doc: Document, mangaUrl: String): SManga.Status {
        val mangas = doc.select("#lineup_recent > div > section, #lineup > div > section:not(.zadankai):not([id])")
        val entry = mangas.firstOrNull { it.selectFirst("div.hgroup > h3 > a")?.attr("href") == mangaUrl }

        return if (entry?.selectFirst("ul > li:last-child > em.is-completed") == null) {
            SManga.Status.ONGOING
        } else {
            SManga.Status.COMPLETED
        }
    }

    private fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        // We need to get the title and thumbnail again.
        // This is only needed if you search by URL, as we have no information about the them.
        // Interestingly the page body has no mention of the title at all. It only exists in <title>
        val match = TITLE_REGEX.matchEntire(document.title())
        title = match?.groups?.get(1)?.value ?: document.title()
        // Twi4 uses the exact same thumbnail at both the main page and manga details
        thumbnailUrl = document.selectFirst("#introduction > header > div > h2 > img")?.attr("abs:src")
        description = document.selectFirst("#introduction > div > div > p")?.text()

        // Determine who are the authors and artists
        // 作者, 原作 -> Author (Also the artist) / Original author (Such as light novel adaptation)
        // 漫画 -> Artist only
        // 提供, etc, etc -> Sponsors, irrelevant stuff
        val staffs = document.select("#introduction > div > section > header > div > h3")
        for (staff in staffs) {
            val role = staff.selectFirst("small")?.text()?.replace("：", "")?.trim() ?: continue
            val name = staff.selectFirst("span")?.text() ?: continue

            when (role) {
                "作者" -> {
                    author = name
                    artist = name
                }
                // If 作者 and 原作 appear at the same time, 原作 will overwrite the author field
                "原作" -> author = name
                "漫画" -> artist = name
            }
        }
    }

    // They have a <noscript> layout! This is surprising
    // Though their manga pages fails to load as it relies on JS
    private fun chapterListParse(doc: Document): List<SChapter> {
        val allChapters = doc.select("#backnumbers > div > ul > li")

        val ret = allChapters.mapNotNull { chapter ->
            val a = chapter.selectFirst("a") ?: return@mapNotNull null
            val match = CHAPTER_REGEX.matchEntire(a.text())
            val chapNumber = match?.groups?.get(2)?.value

            SChapter.create().apply {
                if (chapNumber != null) {
                    this.chapterNumber = chapNumber.toFloat()
                    this.name = "${chapNumber.toInt()} - ${match.groups[1]?.value}"
                    // We can't determine the upload date from the website
                    // Leaving dateUpload unset
                } else {
                    this.name = a.text()
                }
                setUrlWithoutDomain(a.attr("abs:href"))
            }
        }

        return ret.sortedByDescending { it.chapterNumber }
    }

    override fun getChapterUrl(chapter: SChapter): String = hostRoot + chapter.url

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val doc = client.get(hostRoot + chapter.url, Fetch.DOCUMENT).asJsoup()
        // The site interprets 1 page == 1 chapter
        // There should only be 1 article in the document
        val page = doc.selectFirst("article.comic") ?: return emptyList()
        val img = page.selectFirst("div > div > p > img") ?: return emptyList()

        return listOf(Page(0, imageUrl = img.attr("abs:src")))
    }
}
