package eu.kanade.tachiyomi.extension.pt.leituramanga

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException

@Source
abstract class LeituraManga : KeiSource() {
    override val altTitlesHeading = "Títulos alternativos"

    private val apiUrl get() = "https://api.${baseUrl.toHttpUrl().host}"

    private val cdnUrl get() = "https://cdn.${baseUrl.toHttpUrl().host}"

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            when (response.code) {
                403 -> {
                    response.close()
                    throw IOException("Abra primeiramente algum mangá ou qualquer capítulo na WebView")
                }
                429 -> {
                    val retryAfter = response.header("Retry-After") ?: "alguns"
                    response.close()
                    throw IOException("Limite do site atingido. Aguarde $retryAfter segundos.")
                }
            }
            response
        }
        rateLimit(2) { it.host == apiUrl.toHttpUrl().host }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(mangaListUrl(page).addQueryParameter("sort", "view").build())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(mangaListUrl(page).addQueryParameter("sort", "time").build())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = mangaListUrl(page)

        if (query.isNotEmpty()) {
            url.addQueryParameter("keyword", query)
        }

        filters.forEach { filter ->
            when (filter) {
                is GenreFilter -> filter.selectedValue?.let { url.addQueryParameter("genre", it) }
                is StatusFilter -> filter.selectedValue?.let { url.addQueryParameter("status", it) }
                is SortFilter -> url.addQueryParameter("sort", filter.selectedValue)
                else -> {}
            }
        }

        return getMangaList(url.build())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.getOrNull(0) != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        val dto = getMangaPage("$baseUrl/manga/$slug").takeIf { it.contentType != "novel" } ?: return null
        return dto.toSManga(cdnUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val dto = getMangaPage(getMangaUrl(manga))
        val details = dto.toSManga(cdnUrl).apply { url = manga.url }

        if (!fetchChapters) return SMangaUpdate(details, chapters)

        val url = "$apiUrl/api/chapter/get-by-manga-id".toHttpUrl().newBuilder()
            .addQueryParameter("mangaId", dto.id)
            .addQueryParameter("all", "true")
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<MangaResponseDto<ChapterListDto>>()

        return SMangaUpdate(details, result.data.data.map { it.toSChapter(dto.slug) })
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val dto = client.get(getChapterUrl(chapter), Fetch.DOCUMENT)
            .extractNextJs<ChapterPageDto> { it is JsonObject && (it["chapter"] as? JsonObject)?.containsKey("images") == true }
            ?: throw IOException("Páginas não encontradas")

        return dto.chapter.images.mapIndexed { index, image ->
            Page(index, imageUrl = "$cdnUrl/${image.url}")
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val url = "$apiUrl/api/genre".toHttpUrl().newBuilder()
            .addQueryParameter("limit", "200")
            .build()
        return client.get(url, Fetch.XHR).parseAs<MangaResponseDto<GenreListDto>>().data.data
            .sortedBy { it.slug }
            .toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            data?.parseAs<List<GenreDto>>()?.let { add(GenreFilter(it)) }
            add(StatusFilter())
            add(SortFilter())
        },
    )

    private fun mangaListUrl(page: Int) = "$apiUrl/api/manga/".toHttpUrl().newBuilder()
        .addQueryParameter("contentType", "comic")
        .addQueryParameter("limit", "24")
        .addQueryParameter("page", page.toString())

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val result = client.get(url, Fetch.XHR).parseAs<MangaResponseDto<MangaListDto>>()
        val mangas = result.data.data.map { it.toSManga(cdnUrl) }
        val hasNext = result.data.pagination.let { it.page < it.totalPage }
        return MangasPage(mangas, hasNext)
    }

    private suspend fun getMangaPage(url: String): MangaDto = client.get(url, Fetch.DOCUMENT)
        .extractNextJs<MangaDto> { it is JsonObject && "_id" in it && "alternativeTitles" in it }
        ?: throw IOException("Mangá não encontrado")
}
