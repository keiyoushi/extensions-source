package eu.kanade.tachiyomi.extension.es.yuriisland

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
import keiyoushi.utils.applicationContext
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getArray
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.Cache
import okhttp3.OkHttpClient

@Source
abstract class YuriIsland : KeiSource() {

    private val cacheDir = applicationContext.cacheDir.resolve("source_$id").apply { mkdirs() }
    private val cache = Cache(cacheDir, 10 * 1024 * 1024)
    override fun OkHttpClient.Builder.configureClient() = apply {
        cache(cache)
        addNetworkInterceptor { chain ->
            val request = chain.request()
            if (request.url.encodedPath != "/api/library") {
                return@addNetworkInterceptor chain.proceed(request)
            }
            val response = chain.proceed(request)
            response.newBuilder()
                .removeHeader("Cache-Control")
                .removeHeader("Pragma")
                .removeHeader("Vary")
                .header("Cache-Control", "public, max-age=600")
                .build()
        }
    }

    private suspend fun fetchCatalog(): CatalogDto = client.get("$baseUrl/api/library", Fetch.XHR.from("/"))
        .parseAs<CatalogDto>()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangaList = fetchCatalog().works.sortedByDescending { it.views }.map { it.toSManga(baseUrl) }
        return MangasPage(mangaList, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val mangaList = fetchCatalog().works.sortedByDescending { it.updated }.map { it.toSManga(baseUrl) }
        return MangasPage(mangaList, false)
    }

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val catalog = fetchCatalog()

        val chaptersByWork = catalog.chapters
            .groupBy { it.workId }
            .mapValues { (_, chapters) -> chapters.maxOfOrNull { it.number } ?: 0.0 }

        val mangaList = catalog.works
            .asSequence()
            .filter { work ->
                query.isBlank() || with(work) {
                    title.contains(query, ignoreCase = true) ||
                        altTitle.contains(query, ignoreCase = true) ||
                        author.contains(query, ignoreCase = true) ||
                        genres.any { it.contains(query, ignoreCase = true) }
                }
            }
            .filter { work ->
                val statusFilter = filters.filterIsInstance<StatusFilter>()
                    .firstOrNull()

                when (statusFilter?.state) {
                    1 -> work.status.equals("en emisión", ignoreCase = true)
                    2 -> work.status.equals("finalizada", ignoreCase = true)
                    3 -> work.status.equals("pausada", ignoreCase = true)
                    else -> true
                }
            }
            .toList()

        val orderFilter = filters.firstInstanceOrNull<OrderByFilter>()

        val sortedList = when (orderFilter?.state) {
            1 -> mangaList.sortedBy { it.title }
            2 -> mangaList.sortedByDescending { chaptersByWork[it.id] ?: 0.0 }
            else -> mangaList
        }

        return MangasPage(sortedList.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val catalog = fetchCatalog()

        val manga = catalog.works.firstOrNull { it.id == manga.url }
            ?: throw Exception("No se pudo encontrar información del manga")

        val chapters = catalog.chapters.filter { it.workId == manga.id }
            .sortedByDescending { it.number }
            .map { it.toSChapter() }

        return SMangaUpdate(manga = manga.toSManga(baseUrl), chapters = chapters)
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/#obra=${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/#leer=${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = chapter.memo.getArray("pages").parseAs<List<String>>().mapIndexed { index, pageId ->
        Page(index, imageUrl = "$baseUrl/api/media/$pageId")
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        StatusFilter(),
        OrderByFilter(),
    )
}
