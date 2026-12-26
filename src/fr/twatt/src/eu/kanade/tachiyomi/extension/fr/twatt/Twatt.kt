package eu.kanade.tachiyomi.extension.fr.twatt

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.dataimage.DataImageInterceptor
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

@Source
abstract class Twatt : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::coverInterceptor)
        .addInterceptor(DataImageInterceptor())

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchProjects()
        .sortedByDescending { it.readCount }
        .toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = client.get("$baseUrl/api/chapters/latest", Fetch.XHR)
        .parseAs<LatestDto>()
        .chapters
        .map { it.project }
        .distinctBy { it.id }
        .toMangasPage()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val type = filters.firstInstance<TypeFilter>().value
        val status = filters.firstInstance<StatusFilter>().value
        return fetchProjects()
            .filter { it.matches(query) && (type == null || it.type == type) && (status == null || it.status == status) }
            .toMangasPage()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val seriesId = when (url.pathSegments[0]) {
            "serie" -> id
            "chapitre" -> fetchChapter(id).projectId
            else -> return null
        }
        return fetchSeries(seriesId).project.takeUnless { it.isNovel }?.toSManga(baseUrl)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = fetchSeries(manga.url.substringAfterLast('/'))
        return SMangaUpdate(series.project.toSManga(baseUrl), series.toSChapterList())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchChapter(chapter.url.substringAfterLast('/')).toPages(baseUrl)

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(TypeFilter(), StatusFilter())

    private suspend fun fetchProjects(): List<ProjectDto> = client.get("$baseUrl/api/projects", Fetch.XHR)
        .parseAs<ProjectListDto>()
        .projects

    private suspend fun fetchSeries(id: String): SeriesDto = client.get("$baseUrl/api/series/$id", Fetch.XHR).parseAs()

    private suspend fun fetchChapter(id: String): ReaderChapterDto = client.get("$baseUrl/api/chapters/$id", Fetch.XHR)
        .parseAs<ReaderDto>()
        .chapter

    private fun List<ProjectDto>.toMangasPage() = MangasPage(
        mangas = filterNot { it.isNovel }.map { it.toSManga(baseUrl) },
        hasNextPage = false,
    )

    private fun coverInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.fragment != COVER_FRAGMENT) return chain.proceed(request)
        val cover = chain.proceed(request).parseAs<SeriesDto>().project.coverUrl(baseUrl)
        return chain.proceed(request.newBuilder().url(cover).build())
    }
}
