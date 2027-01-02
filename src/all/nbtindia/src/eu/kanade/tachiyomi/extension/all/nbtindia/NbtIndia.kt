package eu.kanade.tachiyomi.extension.all.nbtindia

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.pdf.PdfReader
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.asJsoup
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class NbtIndia : KeiSource() {

    override val supportsLatest = false

    private val pdfReader = PdfReader(this) { url ->
        client.get(url, Fetch.XHR, NO_STORE)
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(pdfReader)

    override fun getHomeUrl(): String = "$baseUrl/e-books/"

    private suspend fun fetchAllBooks(): List<SManga> {
        val doc = client.get("$baseUrl/e-books/", Fetch.DOCUMENT).asJsoup()
        return doc.select(".bootom-wrap").mapNotNull { card ->
            val link = card.selectFirst("a[href]")?.attr("href")?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val title = card.selectFirst("h4")?.text()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val cover = card.selectFirst("img")?.absUrl("src")?.takeIf(String::isNotBlank)

            SManga(
                url = "/e-books/${link.trimStart('/')}",
                title = title,
                author = "National Book Trust, India",
                genres = listOf("Children", "Bilingual"),
                status = SManga.Status.COMPLETED,
                updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
                thumbnailUrl = cover,
            )
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(
        mangas = fetchAllBooks(),
        hasNextPage = false,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim()
        val books = fetchAllBooks().filter { book ->
            trimmed.isEmpty() || book.title.contains(trimmed, ignoreCase = true)
        }
        return MangasPage(mangas = books, hasNextPage = false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val path = url.encodedPath
        if (!path.startsWith("/e-books/web/") || !path.endsWith(".html")) return null
        val name = path.substringAfterLast('/').removeSuffix(".html").replace('_', ' ')
        return SManga(url = path, title = name)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            SManga(
                url = manga.url,
                title = manga.title,
                author = "National Book Trust, India",
                description = "Free bilingual illustrated e-book published by National Book Trust, India.",
                genres = listOf("Children", "Bilingual"),
                status = SManga.Status.COMPLETED,
                updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
                thumbnailUrl = manga.thumbnailUrl,
            )
        },
        chapters = {
            listOf(
                SChapter(
                    url = manga.url,
                    name = "Read E-book",
                    number = 1.0,
                ),
            )
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val readerUrl = "$baseUrl${chapter.url}"
        val doc = client.get(readerUrl, Fetch.DOCUMENT).asJsoup()
        val jsUrl = doc.select("script[src$=.js]")
            .firstOrNull { it.attr("src") != "pdf.js" && it.attr("src") != "viewer.js" }
            ?.absUrl("src")
            ?: return emptyList()

        val js = client.get(jsUrl, Fetch.XHR).body.string()
        val pdfFile = DEFAULT_URL_REGEX.find(js)?.groupValues?.get(1) ?: return emptyList()
        val pdfUrl = "$baseUrl/e-books/web/${pdfFile.trimStart('/')}".toHttpUrl()

        return pdfReader.getPageList(pdfUrl)
    }

    companion object {
        private val NO_STORE = CacheControl.Builder().noStore().build()
        private val DEFAULT_URL_REGEX = Regex("""defaultUrl:\s*\{\s*value:\s*"([^"]+\.pdf)"""")
    }
}
