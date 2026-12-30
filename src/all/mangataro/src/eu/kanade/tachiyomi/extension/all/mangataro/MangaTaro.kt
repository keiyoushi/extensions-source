package eu.kanade.tachiyomi.extension.all.mangataro

import eu.kanade.tachiyomi.multisrc.mangataro.MangaTaro
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MangaTaro : MangaTaro() {

    // The site can't list titles by language, so translations are listed through the groups that upload them
    private val groups get() = translationGroups[lang]

    override val supportsLatest get() = groups == null

    override val supportsFilterFetching get() = groups == null

    // Most of the titles the site relates have no translation
    override val supportsRelatedMangas get() = groups == null

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val groups = groups ?: return super.getPopularMangaList(page)

        return getTranslatedTitles(page, getUploads(groups))
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val groups = groups ?: return super.getSearchMangaList(page, query, filters)
        if (query.isBlank()) return getPopularMangaList(page)

        // The site's search knows alternative names, but returns 50 titles of any language
        return coroutineScope {
            val results = async { searchTitles(query) }
            val uploads = getUploads(groups)
            val ids = results.await().map { it.id }.toSet()

            getTranslatedTitles(page, uploads.filter { it.mangaId in ids || it.titleContains(query.trim()) })
        }
    }

    override fun getFilterList(data: JsonElement?) = if (groups == null) super.getFilterList(data) else FilterList()

    /** The chapters [groups] uploaded, latest first. */
    private suspend fun getUploads(groups: List<Int>): List<GroupChapter> = coroutineScope {
        groups.map { group ->
            val url = "$baseUrl/auth/groups/$group/chapters".toHttpUrl().newBuilder()
                .addQueryParameter("limit", ALL_CHAPTERS.toString())
                .build()

            async { client.get(url, Fetch.XHR).parseAs<GroupChapters>().chapters }
        }.awaitAll()
            .flatten()
            .filter { it.isMedia }
            .sortedByDescending { it.date }
    }

    private suspend fun getTranslatedTitles(page: Int, uploads: List<GroupChapter>): MangasPage {
        val pages = uploads.map { it.mangaId.toString() }.distinct().chunked(TITLES_PER_PAGE)

        return MangasPage(
            mangas = getTitles("include", pages.getOrElse(page - 1) { emptyList() }, orderBy = "include"),
            hasNextPage = page < pages.size,
        )
    }

    companion object {
        // The endpoint has no pages
        private const val ALL_CHAPTERS = 5000
        private const val TITLES_PER_PAGE = 100

        // Ids from the group pages, $baseUrl/groups/<id>
        private val translationGroups = mapOf(
            "pt-BR" to listOf(
                9, // Sirius
                350, // AMA Scans
                352, // Jaoshingan Translations
                466, // Nyxora Scan
                471, // xcution
                477, // TOKIO SCANS
                478, // Rainbow Fairy Scan
                479, // Kakusei Project
            ),
            "it" to listOf(
                15, // Wit Comics
                380, // Ultras Manga Team
            ),
        )
    }
}
