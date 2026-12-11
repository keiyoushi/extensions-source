package eu.kanade.tachiyomi.extension.es.hentaimode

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class HentaiMode : KeiSource() {
    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    override val supportsLatest = false

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == baseUrlHost }

    // ============================== Popular ===============================
    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaList(client.get(baseUrl, Fetch.DOCUMENT).asJsoup())

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select("div.row div[class*=\"book-list\"] > a").map { element ->
            SManga.create().apply {
                setUrlWithoutDomain(element.absUrl("href"))
                title = element.selectFirst(".book-description > p")!!.text()
                thumbnailUrl = element.selectFirst("img")?.absUrl("src")
            }
        }
        return MangasPage(mangas, false)
    }

    // =============================== Latest ===============================
    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    // =============================== Search ===============================
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrlHost) return null
        val id = url.pathSegments.getOrNull(1) ?: return null

        val document = client.get("$baseUrl/g/$id", Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document).apply {
            setUrlWithoutDomain(document.location())
        }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        require(query.length >= 3) { "Please use at least 3 characters!" }

        val url = "$baseUrl/buscar".toHttpUrl()
            .newBuilder()
            .addQueryParameter("s", query)
            .build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // =========================== Manga Details ============================
    private val additionalInfos = listOf("Serie", "Tipo", "Personajes", "Idioma")

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = if (fetchDetails) {
            mangaDetailsParse(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())
        } else {
            manga
        }

        val chapter = SChapter.create().apply {
            url = manga.url.replace("/g/", "/leer/")
            chapterNumber = 1F
            name = "Chapter"
        }

        return SMangaUpdate(details, listOf(chapter))
    }

    private fun mangaDetailsParse(document: Document) = SManga.create().apply {
        thumbnailUrl = document.selectFirst("div#cover img")?.absUrl("src")
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        with(document.selectFirst("div#info-block > div#info")!!) {
            title = selectFirst("h1")!!.text()
            genres = select("div.tag-container:containsOwn(Categorías) a.tag").eachText()
            author = getInfo("Grupo")
            artist = getInfo("Artista")

            description = buildString {
                additionalInfos.forEach { info ->
                    getInfo(info)?.also {
                        append(info)
                        append(": ")
                        append(it)
                        append("\n")
                    }
                }
            }
        }
    }

    private fun Element.getInfo(text: String): String? = select("div.tag-container:containsOwn($text) a.tag")
        .joinToString { it.text() }
        .takeIf(String::isNotEmpty)

    // =============================== Pages ================================
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val script = document.selectFirst("script:containsData(page_image)")!!.data()
        val pagePaths = script.substringAfter("pages = [")
            .substringBefore(",]")
            .substringBefore("]") // Just to make sure
            .split(',')
            .map {
                it.substringAfter(":").substringAfter('"').substringBefore('"')
            }

        return pagePaths.mapIndexed { index, path ->
            Page(index, imageUrl = path)
        }
    }
}
