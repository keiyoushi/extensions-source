package eu.kanade.tachiyomi.extension.en.mycomic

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Source
abstract class MyComic : KeiSource() {

    private suspend fun fetchAllComics(): List<ComicSummaryDto> {
        val result = mutableListOf<ComicSummaryDto>()
        var cursor: String? = null

        while (true) {
            val url = "$baseUrl/api/catalogue".toHttpUrl().newBuilder()
                .addQueryParameter("limit", CATALOGUE_LIMIT.toString())
                .apply {
                    if (cursor != null) addQueryParameter("cursor", cursor)
                }
                .build()
                .toString()

            val response = client.get(url, headers, Fetch.XHR).parseAs<CatalogueResponseDto>()
            result.addAll(response.items)
            cursor = response.nextCursor?.takeIf(String::isNotBlank) ?: break
        }
        return result
    }

    private fun ComicSummaryDto.toSManga() = SManga(
        url = slug,
        title = title,
        author = author?.takeIf(String::isNotBlank),
        artist = artist?.takeIf(String::isNotBlank),
        genres = genres?.mapNotNull { it.genre.name.takeIf(String::isNotBlank) }.orEmpty(),
        status = parseStatus(status),
        thumbnailUrl = coverImage?.let(::resolveUrl),
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val items = fetchAllComics().sortedByDescending { it.views ?: 0L }
        return MangasPage(items.map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val items = fetchAllComics().sortedByDescending { it.updatedAt?.let { date -> Instant.tryParse(date) } ?: 0L }
        return MangasPage(items.map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim()
        val items = fetchAllComics().filter { comic ->
            trimmed.isEmpty() ||
                comic.title.contains(trimmed, ignoreCase = true) ||
                comic.slug.contains(trimmed, ignoreCase = true) ||
                comic.author?.contains(trimmed, ignoreCase = true) == true ||
                comic.genres?.any { it.genre.name.contains(trimmed, ignoreCase = true) } == true
        }
        return MangasPage(items.map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter(String::isNotBlank)
        if (segments.size < 2 || segments[0] != "comic") return null
        val slug = segments[1]
        return SManga(url = slug, title = slug.replace('-', ' '))
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val detail = client.get("$baseUrl/api/comics/slug/${manga.url}", headers, Fetch.XHR)
            .parseAs<ComicDetailDto>()

        return SMangaUpdate(
            manga = {
                SManga(
                    url = detail.slug,
                    title = detail.title,
                    author = detail.author?.takeIf(String::isNotBlank),
                    artist = detail.artist?.takeIf(String::isNotBlank),
                    description = detail.synopsis?.trim()?.takeIf(String::isNotEmpty),
                    genres = detail.genres?.mapNotNull { it.genre.name.takeIf(String::isNotBlank) }.orEmpty(),
                    status = parseStatus(detail.status),
                    thumbnailUrl = detail.coverImage?.let(::resolveUrl) ?: manga.thumbnailUrl,
                )
            },
            chapters = {
                detail.chapters
                    .sortedByDescending { it.number }
                    .map { ch ->
                        val numberLabel = if (ch.number % 1.0 == 0.0) {
                            ch.number.toInt().toString()
                        } else {
                            ch.number.toString()
                        }
                        val name = ch.title?.trim()?.takeIf { it.isNotEmpty() }?.let { title ->
                            if (title.equals("Chapter $numberLabel", ignoreCase = true)) {
                                title
                            } else {
                                "Ch. $numberLabel - $title"
                            }
                        } ?: "Chapter $numberLabel"

                        SChapter(
                            url = ch.id,
                            name = name,
                            number = ch.number,
                            dateUpload = ch.publishedAt?.let { Instant.tryParse(it) } ?: 0L,
                        )
                    }
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val items = mutableListOf<PageItemDto>()
        var cursor: String? = null

        while (true) {
            val url = "$baseUrl/api/chapters/${chapter.url}/pages".toHttpUrl().newBuilder()
                .addQueryParameter("limit", PAGES_LIMIT.toString())
                .apply {
                    if (cursor != null) addQueryParameter("cursor", cursor)
                }
                .build()
                .toString()

            val response = client.get(url, headers, Fetch.XHR).parseAs<PagesResponseDto>()
            items.addAll(response.items)
            cursor = response.nextCursor?.takeIf(String::isNotBlank) ?: break
        }

        return items
            .sortedBy { it.pageNumber }
            .mapIndexed { index, page ->
                Page(index = index, imageUrl = resolveUrl(page.imageUrl))
            }
    }

    private fun resolveUrl(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> "$baseUrl$path"
        else -> "$baseUrl/$path"
    }

    private fun parseStatus(status: String?): SManga.Status = when (status?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "hiatus", "on_hiatus" -> SManga.Status.ON_HIATUS
        "cancelled", "canceled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    companion object {
        private const val CATALOGUE_LIMIT = 50
        private const val PAGES_LIMIT = 100
    }
}
