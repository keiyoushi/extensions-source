package eu.kanade.tachiyomi.extension.fr.lesporoiniens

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
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.coroutines.cancellation.CancellationException

@Source
abstract class LesPoroiniens : KeiSource() {

    companion object {
        private const val SERIES_DATA_SELECTOR = "#series-data-placeholder"
        private const val READER_DATA_SELECTOR = "#reader-data-placeholder"
    }

    override val supportsLatest = false

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val response = chain.proceed(chain.request())
        if (response.code == 403 && response.request.url.encodedPath.startsWith("/data/series/")) {
            val bodyString = response.peekBody(16 * 1024).string()
            if (bodyString.contains("Accès refusé", true) || bodyString.contains("Erreur 404", true)) {
                response.close()
                return@addInterceptor response.newBuilder()
                    .code(404)
                    .message("Not Found")
                    .build()
            }
        }
        response
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchCatalogue().toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) return getPopularMangaList(page)
        if (page > 1) return MangasPage(emptyList(), false)
        return catalogueSearch(trimmedQuery)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val direct = try {
            val document = client.get(url, Fetch.DOCUMENT).asJsoup()
            document.selectFirst(SERIES_DATA_SELECTOR)?.html()?.parseAs<SeriesData>()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (direct != null) return direct.toDetailedSManga()
        val slug = url.pathSegments.firstOrNull { it.isNotEmpty() } ?: return null
        val wanted = slugAlphanumeric(slug)
        val match = fetchCatalogue().firstOrNull {
            slugAlphanumeric(toSlug(it.title)) == wanted
        } ?: return null
        return match.toDetailedSManga()
    }

    private fun slugAlphanumeric(slug: String): String = slug.lowercase().filter { it.isLetterOrDigit() }

    private fun List<SeriesData>.toMangasPage(): MangasPage = MangasPage(map { it.toSManga() }, false)

    private suspend fun catalogueSearch(query: String): MangasPage {
        val matches = fetchCatalogue().filter {
            it.title.contains(query, ignoreCase = true) ||
                it.author?.contains(query, ignoreCase = true) == true ||
                it.artist?.contains(query, ignoreCase = true) == true ||
                it.alternativeTitles?.any { title -> title.contains(query, ignoreCase = true) } == true
        }
        return matches.toMangasPage()
    }

    private suspend fun fetchCatalogue(): List<SeriesData> {
        val config = client.get("$baseUrl/data/config.json", Fetch.XHR).parseAs<ConfigResponse>()
        return fetchSeriesFiles(config.localSeriesFiles)
    }

    private suspend fun fetchSeriesFiles(fileNames: List<String>): List<SeriesData> = coroutineScope {
        fileNames.map { fileName ->
            async {
                try {
                    client.get("$baseUrl/data/series/$fileName", Fetch.XHR).parseAs<SeriesData>()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val seriesData = document.selectFirst(SERIES_DATA_SELECTOR)!!.html().parseAs<SeriesData>()
        return SMangaUpdate(seriesData.toDetailedSManga(), buildChapterList(seriesData))
    }

    private fun buildChapterList(seriesData: SeriesData): List<SChapter> {
        val chapters = seriesData.chapters ?: return emptyList()
        val chapterList = mutableListOf<SChapter>()
        val multipleChapters = chapters.size > 1
        val mangaUrl = seriesData.mangaUrl

        for ((chapterNumber, chapterData) in chapters) {
            if (chapterData.licencied) continue

            val title = chapterData.title ?: ""
            val volumeNumber = chapterData.volume ?: ""

            val baseName = if (multipleChapters) {
                buildString {
                    if (volumeNumber.isNotBlank()) append("Vol. $volumeNumber ")
                    append("Ch. $chapterNumber")
                    if (title.isNotBlank()) append(" – $title")
                }
            } else {
                if (title.isNotBlank()) "One Shot – $title" else "One Shot"
            }

            val chapter = SChapter.create().apply {
                name = baseName
                url = "$mangaUrl/$chapterNumber"
                number = chapterNumber.toDoubleOrNull() ?: Double.NaN
                volume = chapterData.volume?.toIntOrNull()
                dateUpload = chapterData.lastUpdated * 1000L
            }
            chapterList.add(chapter)
        }

        return chapterList.sortedByDescending { it.number.sortKey() }
    }

    private fun Double?.sortKey() = this?.takeIf { !it.isNaN() } ?: Double.NEGATIVE_INFINITY

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val chapterNumber = chapter.url.trimEnd('/').substringAfterLast('/')
        val jsonData = document.selectFirst(READER_DATA_SELECTOR)!!.html()

        val readerData = jsonData.parseAs<LocalReaderData>()
        val chapterData = readerData.series.chapters?.get(chapterNumber)
            ?: throw NoSuchElementException("Chapter data not found for chapter $chapterNumber")

        val chapterUrl = chapterData.groups?.values?.firstOrNull()
            ?: throw NoSuchElementException("Chapter URL not found for chapter $chapterNumber")

        val imageUrls = if (chapterUrl.contains("imgchest")) {
            val chapterId = chapterUrl.substringAfterLast("/")
            client.get("$baseUrl/api/imgchest-chapter-pages?id=$chapterId", Fetch.XHR).parseAs<List<PageData>>()
                .map { it.link }
        } else {
            client.get("$baseUrl$chapterUrl", Fetch.XHR).parseAs<List<String>>()
        }
        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }
}
