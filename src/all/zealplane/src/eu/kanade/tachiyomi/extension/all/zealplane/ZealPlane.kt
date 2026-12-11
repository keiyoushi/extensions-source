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
abstract class ZealPlane : KeiSource() {

    private val apiUrl get() = baseUrl.replace("://www.", "://api.") + "/api"

    override suspend fun getPopularMangaList(page: Int): MangasPage = series().sortedByDescending { it.views }.toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = series().sortedByDescending { it.newest }.toMangasPage()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val search = query.trim()
        return series().filter { series -> series.projects.any { it.name.contains(search, ignoreCase = true) } }.toMangasPage()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() !in listOf("details", "viewer")) return null
        // Path segments are <projectId>-<name slug>
        val id = url.pathSegments.getOrNull(1)?.substringBefore('-') ?: return null
        return series().firstOrNull { it.hasUrl("/details/$id") }?.toSManga(baseUrl)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = series().firstOrNull { it.hasUrl(manga.url) } ?: throw Exception("This title is no longer on ZealPlane")
        return SMangaUpdate(series.toSManga(baseUrl), series.toChapters())
    }

    // Some projects listed in the catalogue are missing from the project endpoint
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = chapter.url.substringAfterLast('/')
        val project = projects().firstOrNull { it.projectId == id } ?: throw Exception("This chapter is no longer on ZealPlane")
        return project.pages.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    private suspend fun projects(): List<ProjectDto> = client.get("$apiUrl/projects", Fetch.XHR).parseAs()

    private suspend fun series(): List<Series> = projects().toSeries()

    private fun List<Series>.toMangasPage() = MangasPage(map { it.toSManga(baseUrl) }, false)
}
