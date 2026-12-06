package eu.kanade.tachiyomi.extension.ar.mangatik

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaTik : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    private fun Response.toMangasPage(): MangasPage {
        val doc = asJsoup()

        val mangas = doc.select("article.manga-card").map { article ->
            SManga.create().apply {
                val a = article.selectFirst(".manga-title > a")!!
                title = a.text()
                setUrlWithoutDomain(a.absUrl("href"))
                thumbnailUrl = article.selectFirst("img.manga-poster")?.let {
                    it.attr("abs:data-src").ifEmpty { it.attr("abs:src") }
                }
            }
        }

        val hasNextPage = doc.select("a.btn").any { el ->
            el.text().contains("التالي") && el.attr("href").startsWith("?page=")
        }

        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Popular ==============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder().apply {
            addQueryParameter("sort", "views")
            addQueryParameter("page", page.toString())
        }.build()
        return client.get(url, Fetch.DOCUMENT).toMangasPage()
    }

    // ============================== Latest ==============================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/latest".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
        }.build()
        return client.get(url, Fetch.DOCUMENT).toMangasPage()
    }

    // ============================== Search ==============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder().apply {
            addQueryParameter("q", query)
            addQueryParameter("page", page.toString())
        }.build()
        return client.get(url, Fetch.DOCUMENT).toMangasPage()
    }

    // ========================= Details & Chapters =========================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1) ?: return null
        val manga = SManga.create().apply {
            this.url = "/manga/$slug"
        }
        return getMangaUpdate(manga, emptyList(), true, false).manga().apply {
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val doc = client.get("$baseUrl${manga.url}".toHttpUrl(), Fetch.DOCUMENT).asJsoup()
        val data: MangaJsonLd = doc.selectFirst("script[type=application/ld+json]")
            ?.data()
            ?.parseAs()
            ?: throw Exception("Unable to find manga data")

        val chapterList = doc.select("a.chapter-item-card").map { a ->
            val chapterNumber = a.attr("data-chapter")
            val spans = a.select("span").eachText()
            SChapter.create().apply {
                setUrlWithoutDomain(a.absUrl("href"))
                name = spans.firstOrNull { it.startsWith("الفصل") } ?: "الفصل $chapterNumber"
                this.chapterNumber = chapterNumber.toFloatOrNull() ?: -1f
                dateUpload = dateFormat.tryParseDate(spans.lastOrNull())
            }
        }

        val info = SManga.create().apply {
            this.url = manga.url
            title = data.name
            description = data.description
            genre = data.genre?.joinToString()
            thumbnailUrl = data.image?.url
            author = data.author?.name?.takeUnless {
                it.isEmpty() || it.equals("unknown", true) || it.equals("updating", true)
            }
            status = doc.select("span.badge").firstNotNullOfOrNull { statusMap[it.text()] } ?: SManga.Status.UNKNOWN
        }

        return SMangaUpdate(info, chapterList)
    }

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    private val statusMap = mapOf(
        "مستمر" to SManga.Status.ONGOING,
        "مكتمل" to SManga.Status.COMPLETED,
        "متوقف" to SManga.Status.ON_HIATUS,
    )

    // ============================== Pages ==============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val doc = client.get("$baseUrl${chapter.url}".toHttpUrl(), Fetch.DOCUMENT).asJsoup()
        return doc.select("img.webtoon-image").mapIndexed { index, img ->
            Page(index, imageUrl = img.attr("abs:src"))
        }
    }
}
