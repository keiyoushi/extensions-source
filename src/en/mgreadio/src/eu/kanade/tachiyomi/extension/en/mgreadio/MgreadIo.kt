package eu.kanade.tachiyomi.extension.en.mgreadio

import eu.kanade.tachiyomi.multisrc.initmanga.InitManga
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import java.time.ZoneId
import java.time.ZoneOffset

@Source
abstract class MgreadIo : InitManga() {

    override val mangaUrlDirectory = "manga"

    override val popularUrlSlug = "manga-ranking"

    override val latestUrlSlug = "recently-updated"

    override val chapterPrefix = "Chapter"

    override val altTitleLabel = "Alternative title"

    override val siteZone: ZoneId = ZoneOffset.ofHours(7)

    override suspend fun getPopularMangaList(page: Int): MangasPage = super.getPopularMangaList(page).withoutAnime()

    override suspend fun getLatestMangaList(page: Int): MangasPage = super.getLatestMangaList(page).withoutAnime()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) return super.getSearchMangaList(page, query, filters).withoutAnime()

        return getMangaList(siteUrl("advanced-filter").apply { addFilters(filters) }, page).withoutAnime()
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = super.getRelatedMangaList(manga).filterNot { it.isAnime() }

    override suspend fun fetchFilterData(): JsonElement = client.get(siteUrl("advanced-filter").addPathSegment("").build(), Fetch.DOCUMENT).asJsoup()
        .select("input[name='genre[]'][data-genre-name][value]:not([value=anime])")
        .map { GenreOption(it.attr("data-genre-name"), it.attr("value")) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf(
            Filter.Header("Filters are only applied when the search text is empty."),
            TypeFilter(),
            StatusFilter(),
            AgeRatingFilter(),
            RatingMinFilter(),
            RatingMaxFilter(),
            SortFilter(),
        )
        data?.parseAs<List<GenreOption>>()?.takeIf { it.isNotEmpty() }?.let {
            filters += GenreFilter(it)
        }
        return FilterList(filters)
    }

    // Anime episode posts listed among the series
    private fun SManga.isAnime() = url.removePrefix("/$mangaUrlDirectory/").startsWith("anime-")

    private fun MangasPage.withoutAnime() = MangasPage(mangas.filterNot { it.isAnime() }, hasNextPage)
}
