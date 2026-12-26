package eu.kanade.tachiyomi.extension.es.capibaracomics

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class CapibaraComics : KeiSource() {

    override val supportsLatest = false

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = this
        // The reader API sends no caching headers, so the six planches a single call returns would
        // otherwise be refetched one by one. Marking it cacheable lets a window be reused across them.
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val url = chain.request().url
            if (response.isSuccessful && url.host == COMICFURY_HOST && url.encodedPath == "/api.php") {
                response.newBuilder()
                    .header("Cache-Control", "public, max-age=600")
                    .removeHeader("Pragma")
                    .build()
            } else {
                response
            }
        }

    // Every title belongs to one ComicFury account, so its public profile is the catalogue: a title
    // the team adds later shows up on its own, and no slug is hardcoded.
    private suspend fun accountMangaList(): List<SManga> {
        val document = client.get(ACCOUNT_URL, Fetch.DOCUMENT).asJsoup()
        return document.select("div.usercomic").map { comic ->
            val slug = comic.selectFirst("a[href*=/read/]")!!.attr("href")
                .trimEnd('/').substringAfterLast('/')
            SManga(
                url = slug,
                title = comic.selectFirst("a.pcomictitle")!!.text(),
                thumbnailUrl = comic.selectFirst("a.profile-webcomic-avatar img, img[src*=/comicavatars/]")
                    ?.absUrl("src"),
            )
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(accountMangaList(), hasNextPage = false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(
        accountMangaList().filter { it.title.contains(query, ignoreCase = true) },
        hasNextPage = false,
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.toSlug() ?: return null
        val manga = accountMangaList().firstOrNull { it.url == slug } ?: return null
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    // Accepts a title's own pages and its ComicFury profile, but only for a slug the account owns.
    private fun HttpUrl.toSlug(): String? = when {
        host.endsWith(".${seriesDomain()}") -> host.substringBefore(".")
        host == COMICFURY_HOST && pathSegments.firstOrNull() == "read" -> pathSegments.getOrNull(1)
        host == COMICFURY_HOST && pathSegments.firstOrNull() == "comicprofile.php" -> queryParameter("url")
        else -> null
    }?.takeIf { it.isNotBlank() }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) mangaDetails(manga) else manga },
        chapters = { if (fetchChapters) chapterList(manga) else chapters },
    )

    private suspend fun mangaDetails(manga: SManga): SManga {
        val url = "$COMICFURY_URL/comicprofile.php".toHttpUrl().newBuilder()
            .addQueryParameter("url", manga.url)
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val info = document.selectFirst("div.profileinfobox")
        return SManga(
            url = manga.url,
            title = info?.selectFirst("div.authorname")?.ownText()?.takeIf { it.isNotEmpty() }
                ?: manga.title,
            thumbnailUrl = document.selectFirst("img[src*=/comicavatars/]")?.absUrl("src")
                ?: manga.thumbnailUrl,
            banner = document.selectFirst("div.comicbanner-small img")?.absUrl("src"),
            author = document.select("div.profilecategory").firstOrNull { category ->
                category.selectFirst("h2.pchead")?.text().equals("Authors", ignoreCase = true)
            }?.select("a.authorname")?.joinToString { it.text() }?.takeIf { it.isNotBlank() },
            description = MarkdownDescription.Builder()
                .description(info?.selectFirst("em")?.text())
                .build(),
            genres = document.metaInfo("Genre")?.select("a")?.map { it.text() }.orEmpty(),
            status = when (document.metaInfo("Activity status")?.text()?.lowercase()) {
                "active" -> SManga.Status.ONGOING
                "completed", "finished" -> SManga.Status.COMPLETED
                "on hiatus", "hiatus" -> SManga.Status.ON_HIATUS
                "discontinued", "abandoned" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            initialized = true,
        )
    }

    private fun Document.metaInfo(label: String): Element? = select("div.user-metadata-small-info").firstOrNull {
        it.selectFirst("span.infoname")?.text()?.startsWith(label, ignoreCase = true) == true
    }?.selectFirst("span.info")

    private suspend fun chapterList(manga: SManga): List<SChapter> {
        val slug = manga.url
        val document = client.get("${subUrl(slug)}/archive/", Fetch.DOCUMENT).asJsoup()
        val wid = WCID_REGEX.find(document.html())!!.groupValues[1]
        val memo = buildJsonObject {
            put("slug", slug)
            put("wid", wid)
        }
        val chapterBlocks = document.select("div.chapter")
        if (chapterBlocks.isEmpty()) {
            // A comic with no chapter divisions is served as a single chapter of every planche.
            return listOf(
                SChapter(
                    url = SINGLE_CHAPTER,
                    name = manga.title,
                    number = 1.0,
                    memo = memo,
                ),
            )
        }
        return chapterBlocks.map { block ->
            // Some comics expose a single untitled chapter block; fall back to the series title.
            val name = block.selectFirst("div.chapter-title a")!!.textOrNull() ?: manga.title
            val id = block.selectFirst("div.chapter-more a")!!.attr("href")
                .trimEnd('/').substringAfterLast('/')
            SChapter(
                url = id,
                name = name,
                number = NUMBER_REGEX.find(name)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
                thumbnail = block.selectFirst("div.chapter-cover img")?.absUrl("src")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { SChapter.Thumbnail(it, aspectRatio = 200.0 / 142.0) },
                memo = memo,
            )
        }.asReversed()
    }

    override fun getMangaUrl(manga: SManga): String = "${subUrl(manga.url)}/"

    override fun getChapterUrl(chapter: SChapter): String {
        val slug = chapter.memo.getString("slug")
        return if (chapter.url == SINGLE_CHAPTER) {
            "${subUrl(slug)}/archive/"
        } else {
            "${subUrl(slug)}/archive/${chapter.url}"
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val slug = chapter.memo.getString("slug")
        val wid = chapter.memo.getString("wid")
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val planches = document.select("a[href*=/comics/pl/]")
            .map { it.attr("href").substringAfter("/comics/pl/").trimEnd('/').substringBefore('/') }
            .filter { it.isNotEmpty() }
            .distinct()
        return planches.mapIndexed { index, comicId ->
            // The reader API returns the six planches after an anchor, so each window of six shares one
            // cached call. The first planche has no predecessor and is read from its own page. The
            // comicId travels as a fragment: it picks the planche out of the shared response without
            // changing the request sent on the wire.
            val url = if (index == 0) {
                "${subUrl(slug)}/comics/pl/$comicId/"
            } else {
                readerApiUrl(wid, planches[((index - 1) / 6) * 6]).toString()
            }
            Page(index, url = "$url#$comicId")
        }
    }

    override suspend fun getImageUrl(page: Page): String {
        val (url, comicId) = page.url.split("#")
        if ("/api.php" in url) {
            val response = client.get(url, Fetch.XHR)
            val html = response.parseAs<ReaderResponseDto>().html
            val document = Jsoup.parseBodyFragment(html, COMICFURY_URL)
            return document.selectFirst(
                "div.is--comic-page[data-comicid=\"$comicId\"] img[src*=\"$IMAGE_HOST/comics/\"]",
            )!!.absUrl("src")
        }
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return document.selectFirst(
            "#comicimage, div.comicimagewrap img, img[src*=\"$IMAGE_HOST/comics/\"]",
        )!!.absUrl("src")
    }

    // ComicFury serves each title on its own "<slug>.thecomicseries.com" subdomain.
    private fun seriesDomain() = baseUrl.toHttpUrl().host.substringAfter(".")

    private fun subUrl(slug: String) = "https://$slug.${seriesDomain()}"

    private fun readerApiUrl(wid: String, comicId: String): HttpUrl = "$COMICFURY_URL/api.php".toHttpUrl().newBuilder()
        .addQueryParameter("url", "webcomic/id/$wid/comicid/$comicId/getonsitereadercomics")
        .build()

    companion object {
        private const val COMICFURY_HOST = "comicfury.com"
        private const val COMICFURY_URL = "https://$COMICFURY_HOST"
        private const val IMAGE_HOST = "img.comicfury.com"
        private const val ACCOUNT_URL = "$COMICFURY_URL/profile.php?username=Capibara_Comics"
        private const val SINGLE_CHAPTER = "archive"
        private val WCID_REGEX = Regex("""wcid=(\d+)""")
        private val NUMBER_REGEX = Regex("""[Nn][ºo°]\s*(\d+)""")
    }
}
