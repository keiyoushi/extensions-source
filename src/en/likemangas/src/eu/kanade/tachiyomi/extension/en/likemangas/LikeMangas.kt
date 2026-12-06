package eu.kanade.tachiyomi.extension.en.likemangas

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document

@Source
abstract class LikeMangas : KeiSource() {

    // ============================== Popular ==============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("hot")
            .addQueryParameter("page", page.toString())
            .build()

        return parseFilteredManga(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // ============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("search/lastest-chap")
            .addQueryParameter("page", page.toString())
            .build()

        return parseFilteredManga(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("search")
            .addQueryParameter("act", "search")
            .addQueryParameter("page", page.toString())
            .apply {
                if (query.isNotBlank()) {
                    addQueryParameter("keyword", query.trim())
                }
            }
            .build()

        return parseFilteredManga(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // ============================== Details ==============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() != "comic") return null

        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val mangaUrl = "/comic/$slug"

        return fetchMangaUpdate(
            manga = SManga.create().apply {
                this.url = mangaUrl
                title = slug
            },
            chapters = emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val updatedManga = if (fetchDetails) {
            parseMangaDetails(document, manga)
        } else {
            manga
        }

        val updatedChapters = if (fetchChapters) {
            loadChapters(manga, document)
        } else {
            chapters
        }

        return SMangaUpdate(updatedManga, updatedChapters)
    }

    // ============================== Chapters =============================

    private suspend fun loadChapters(manga: SManga, document: Document): List<SChapter> {
        val mangaId = document.selectFirst("#title-detail-manga")?.attr("data-manga").orEmpty()
        if (mangaId.isBlank()) return parseChapters(document)

        val firstPage = client.get(loadListChapterUrl(mangaId, 1), Fetch.XHR.from(getMangaUrl(manga)))
            .parseAs<ChapterListDto>()
        val firstPageChapters = firstPage.toChapters(baseUrl)
        val lastPage = firstPage.lastPage()

        if (lastPage <= 1) return firstPageChapters

        val remainingPages = coroutineScope {
            (2..lastPage).map { page ->
                async {
                    client.get(loadListChapterUrl(mangaId, page), Fetch.XHR.from(getMangaUrl(manga)))
                        .parseAs<ChapterListDto>()
                        .toChapters(baseUrl)
                }
            }.awaitAll()
        }.flatten()

        return firstPageChapters + remainingPages
    }

    private fun loadListChapterUrl(mangaId: String, page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder()
        .addPathSegments("ajax/load_list_chapter")
        .addQueryParameter("manga_id", mangaId)
        .addQueryParameter("page_num", page.toString())
        .addQueryParameter("chap_id", "0")
        .addQueryParameter("keyword", "")
        .build()

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val nextImageToken = document.selectFirst("div.reading input#next_img_token")?.attr("value").orEmpty()
        val imageCdnUrl = document.selectFirst("div.reading #currentlink")?.attr("value").orEmpty()

        if (nextImageToken.isNotBlank() && imageCdnUrl.isNotBlank()) {
            return parseNextImageToken(nextImageToken, imageCdnUrl)
        }

        return parsePageList(document)
    }
}

// =============================== Parsing ===============================

internal fun urlWithoutDomain(url: String, baseUrl: String): String {
    val trimmed = url.trim()
    val httpUrl = trimmed.toHttpUrlOrNull()
        ?: baseUrl.toHttpUrlOrNull()?.resolve(trimmed)
        ?: return trimmed.ifEmpty { "/" }

    return buildString {
        append(httpUrl.encodedPath.ifEmpty { "/" })
        httpUrl.encodedQuery?.let {
            append('?').append(it)
        }
        httpUrl.encodedFragment?.let {
            append('#').append(it)
        }
    }
}

internal fun parseFilteredManga(document: Document): MangasPage {
    val mangas = document.select("div.card:has(.title-manga)").mapNotNull { element ->
        val anchor = element.selectFirst(".title-manga a") ?: return@mapNotNull null
        val title = anchor.text()
        val url = anchor.absUrl("href")

        if (title.isBlank() || url.isBlank()) return@mapNotNull null

        SManga.create().apply {
            this.url = urlWithoutDomain(url, document.baseUri())
            this.title = title
            thumbnailUrl = element.selectFirst("img.card-img-top")?.absUrl("src")
                ?.ifBlank { null }
        }
    }

    val hasNextPage = document.selectFirst("ul.pagination a[href]:contains(»)") != null

    return MangasPage(mangas, hasNextPage)
}

internal fun parseMangaDetails(document: Document, manga: SManga): SManga = SManga.create().apply {
    url = manga.url
    title = document.selectFirst("h1.title-detail")?.text()?.takeIf { it.isNotBlank() } ?: manga.title
    thumbnailUrl = document.selectFirst(".col-image img")?.absUrl("src")?.ifBlank { null }
    description = document.selectFirst("#summary")?.text()?.takeIf { it.isNotBlank() }
        ?: document.selectFirst("#summary_shortened")?.text()?.takeIf { it.isNotBlank() }
    genre = document.select(".list-info .kind .col-8 a").joinToString { it.text() }
    status = parseStatus(document.selectFirst(".list-info .status .col-8")?.text())
    initialized = true
}

internal fun parseChapters(document: Document): List<SChapter> = document
    .select(".wp-manga-chapter")
    .mapNotNull { it.toChapter(document.baseUri()) }

internal fun parseNextImageToken(token: String, imageCdnUrl: String): List<Page> {
    val tokenPart = token.split(".").getOrNull(1) ?: return emptyList()
    val decodedToken = String(decodeBase64(tokenPart), Charsets.UTF_8)
    val imageNames = decodedToken.parseAs<NextImageTokenDto>().imageNames()
    val cdnUrl = imageCdnUrl.trimEnd('/')

    return imageNames.mapIndexed { index, imageName ->
        Page(index, imageUrl = "$cdnUrl/${imageName.trimStart('/')}")
    }
}

internal fun parsePageList(document: Document): List<Page> {
    val images = document.select(".reading-detail.box_doc img:not(noscript img)")
        .ifEmpty { document.select(".page-chapter img:not(noscript img)") }

    return images.mapNotNull { element ->
        element.absUrl("src").ifBlank { element.absUrl("data-src") }.ifBlank { null }
    }.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
}

internal fun parseStatus(status: String?): SManga.Status {
    val value = status?.lowercase() ?: return SManga.Status.UNKNOWN

    return when {
        value.contains("complete") || value.contains("completed") -> SManga.Status.COMPLETED
        value.contains("in process") || value.contains("in-process") || value.contains("ongoing") -> SManga.Status.ONGOING
        value.contains("pause") || value.contains("hiatus") -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }
}
