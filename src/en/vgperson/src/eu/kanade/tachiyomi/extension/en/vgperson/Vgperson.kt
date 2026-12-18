package eu.kanade.tachiyomi.extension.en.vgperson

import android.os.Build.VERSION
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
import keiyoushi.utils.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

@Source
abstract class Vgperson : KeiSource() {

    override val supportsLatest = false

    private val homeUrl = "$baseUrl/other/mangaviewer.php"

    private val userAgent =
        "Mozilla/5.0 (Android ${VERSION.RELEASE}; Mobile) Tachiyomi/${AppInfo.getVersionName()}"

    override fun Headers.Builder.configureHeaders() = apply {
        set("User-Agent", userAgent)
    }

    override fun getHomeUrl(): String = homeUrl

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(homeUrl, Fetch.DOCUMENT).asJsoup()

        val mangas = document.select(".content a[href^=?m]").map { element ->
            SManga.create().apply {
                title = element.text()
                url = element.attr("href")
                thumbnailUrl = getCover(title)
            }
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(homeUrl + manga.url, Fetch.DOCUMENT).asJsoup()

        val manga = SManga.create().apply {
            title = document.selectFirst(".title")!!.text()
            thumbnailUrl = getCover(title)
            status = when (document.select("div.content .complete").text()) {
                "(Complete)" -> SManga.Status.COMPLETED
                "(Series in Progress)" -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            }
            description = buildString {
                document.selectFirst(".content")!!.childNodes().drop(5).takeWhile {
                    it.nodeName() != "table"
                }.forEach {
                    if (it is TextNode) {
                        append(it.text())
                    } else if (it is Element) {
                        if (it.tagName() == "br") {
                            append("\n")
                        } else {
                            append(it.text())
                        }
                    }
                }
            }
        }

        val chapters = document.select(".chaptertable tbody tr").map { element ->
            SChapter.create().apply {
                element.selectFirst("td > a")!!.let {
                    name = it.text()
                    url = it.attr("href")
                }

                // append the name if it exists & remove the occasional hyphen
                element.selectFirst("td:last-child:not(:first-child)")?.let {
                    name += " - ${it.text().substringAfter("- ")}"
                }

                val fullUrl = "$homeUrl$url".toHttpUrl()

                // hardcode special chapter numbers for Three Days of Happiness
                chapterNumber = fullUrl.queryParameter("c")?.toFloat()
                    ?: (16.5f + fullUrl.queryParameter("b")!!.toFloat() / 10)
                scanlators = listOf("vgperson")
            }
        }.reversed()

        return SMangaUpdate(manga, chapters)
    }

    override fun getMangaUrl(manga: SManga): String = homeUrl + manga.url

    override fun getChapterUrl(chapter: SChapter): String = homeUrl + chapter.url

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(homeUrl + chapter.url, Fetch.DOCUMENT).asJsoup()

        return document.select("img").mapIndexed { i, img ->
            Page(i, imageUrl = img.attr("abs:src"))
        }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(
        mangas = getPopularMangaList(1).mangas.filter { it.title.contains(query, true) },
        false,
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[1] != "mangaviewer.php" || !url.queryParameterNames.contains("m")) {
            return null
        }

        val slug = "?m=${url.queryParameter("m")}"
        val manga = SManga.create().apply {
            this.url = "?m=${url.queryParameter("m")}"
        }

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply {
                this.url = slug
                initialized = true
            }
    }

    // get known manga covers from imgur
    private fun getCover(title: String) = when (title) {
        "The Festive Monster's Cheerful Failure" -> "kEK10GL.png"
        "Azure and Claude" -> "buXnlmh.jpg"
        "Three Days of Happiness" -> "kL5dvnp.jpg"
        else -> null
    }?.let { "https://i.imgur.com/$it" }

    override suspend fun getLatestMangaList(page: Int) = throw UnsupportedOperationException()
}
