package eu.kanade.tachiyomi.extension.all.zealplane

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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Zealplane : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(fetchCatalog().sortedByDescending { it.views ?: 0 }.map { it.toSManga() }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(fetchCatalog().sortedByDescending { it.updatedAt ?: "" }.map { it.toSManga() }, false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val q = query.trim().lowercase()
        val results = fetchCatalog()
            .filter { q.isBlank() || it.matches(q) }
            .map { it.toSManga() }
        return MangasPage(results, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.encodedPath.trimEnd('/').substringAfterLast('/').substringBefore('-').takeIf { it.isNotBlank() }
            ?: return null
        val project = runCatching { fetchProject(id) }.getOrNull()
        if (project != null) return project.toSManga()
        // Detail URLs key on the document id, which can differ from projectId; resolve via the catalog.
        return fetchCatalog().firstOrNull { it.id == id }?.toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val project = runCatching { fetchProject(manga.url) }.getOrNull()
            ?: fetchCatalog().firstOrNull { it.id == manga.url }
        val details = project?.toSManga() ?: manga
        details.initialized = true
        val chapterList = listOfNotNull(project?.toSChapter())
        return SMangaUpdate(
            manga = { if (fetchDetails) details else manga },
            chapters = { if (fetchChapters) chapterList else chapters },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val project = fetchProject(chapter.url) ?: return emptyList()
        return project.pageList.mapIndexed { index, url ->
            Page(index, imageUrl = if (url.startsWith("/")) "$baseUrl$url" else url)
        }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/project/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/project/${chapter.url}"

    private suspend fun fetchCatalog(): List<ProjectDto> = client.get("$baseUrl/api/projects", Fetch.XHR).parseAs<List<ProjectDto>>()

    private suspend fun fetchProject(projectId: String): ProjectDto? = client.get("$baseUrl/api/projects/id/$projectId", Fetch.XHR).parseAs<ProjectResponse>().project
}
