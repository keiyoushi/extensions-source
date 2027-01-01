package eu.kanade.tachiyomi.extension.en.lagoonscans

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.array
import keiyoushi.utils.getArray
import keiyoushi.utils.int
import keiyoushi.utils.long
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.jsoup.nodes.Element
import java.text.Normalizer
import kotlin.time.Clock
import kotlin.time.Instant

@Source
abstract class LagoonScans : MangaThemesia() {

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val catalogue = fetchCatalogue()

        var status = ""
        var type = ""
        var order = ""
        val includedGenres = mutableSetOf<Int>()
        val excludedGenres = mutableSetOf<Int>()

        filters.forEach { filter ->
            when (filter) {
                is StatusFilter -> status = filter.selectedValue()
                is TypeFilter -> type = filter.selectedValue()
                is OrderByFilter -> order = filter.selectedValue()
                is GenreListFilter -> filter.state.forEach { genre ->
                    val genreId = genre.value.toIntOrNull()
                    if (genreId != null) {
                        when (genre.state) {
                            Filter.TriState.STATE_INCLUDE -> includedGenres += genreId
                            Filter.TriState.STATE_EXCLUDE -> excludedGenres += genreId
                        }
                    }
                }
                else -> Unit
            }
        }

        val tokens = normalizeSearch(query).split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        val filtered = catalogue.series.filter { series ->
            (status.isEmpty() || series.status.equals(status, ignoreCase = true)) &&
                (type.isEmpty() || series.type.equals(type, ignoreCase = true)) &&
                includedGenres.all { it in series.genreIds } &&
                excludedGenres.none { it in series.genreIds } &&
                tokens.all { it in series.searchText }
        }

        val sorted = when (order) {
            "popular", "rating" -> filtered.sortedWith(
                compareByDescending<CatalogueSeries> { it.rating }.thenByDescending { it.updatedAt },
            )
            "title" -> filtered.sortedBy { it.title }
            "titlereverse" -> filtered.sortedByDescending { it.title }
            "latest" -> filtered.sortedByDescending { it.addedAt }
            else -> filtered.sortedByDescending { it.updatedAt }
        }

        val start = (page - 1) * PAGE_SIZE
        val mangas = sorted.drop(start).take(PAGE_SIZE).map { it.toSManga() }
        return MangasPage(mangas, start + PAGE_SIZE < sorted.size)
    }

    override suspend fun fetchFilterData(): JsonElement = fetchCatalogue().genres
        .sortedByDescending { it.count }
        .map {
            GenreData(
                it.name.replaceFirstChar { char -> char.titlecase() },
                it.id.toString(),
            )
        }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(super.getFilterList(data).filterNot { it is AuthorFilter || it is YearFilter })

    override val seriesDetailsSelector = "div#lgs"
    override val seriesTitleSelector = "#ti h1"
    override val seriesArtistSelector = "dl div:has(> dt:containsOwn(Artist)) > dd"
    override val seriesAuthorSelector = "dl div:has(> dt:containsOwn(Author)) > dd"
    override val seriesDescriptionSelector = "#syn"
    override val seriesAltNameSelector = "#ti .al"
    override val seriesGenreSelector = "#ti .gn a"
    override val seriesTypeSelector = "dl div:has(> dt:containsOwn(Type)) > dd"
    override val seriesStatusSelector = "dl div:has(> dt:containsOwn(Status)) > dd"
    override val seriesThumbnailSelector = "img.cvr"

    override fun chapterListSelector() = "#cl li"

    // Keep the path-style chapter URLs already stored in users' libraries.
    @Suppress("KeiUrlWithoutDomain")
    override fun chapterFromElement(element: Element): SChapter {
        val link = element.selectFirst("a[href]")!!
        return SChapter(
            url = getUrlWithoutDomain(link.absUrl("href")),
            name = element.selectFirst(".n")!!.text(),
            number = element.attr("data-n").toDoubleOrNull() ?: Double.NaN,
            dateUpload = Instant.tryParse(element.selectFirst("time[datetime]")?.attr("datetime")),
        )
    }

    private suspend fun fetchCatalogue(): Catalogue {
        val cacheBucket = Clock.System.now().toEpochMilliseconds() / CATALOGUE_CACHE_BUCKET_MS
        val root = client.get("$baseUrl/wp-content/uploads/lagoon/all.js?t=$cacheBucket", Fetch.XHR).parseAs<JsonObject>()
        val genres = root.getArray("genres").map { element ->
            val values = element.array
            CatalogueGenre(values[0].string, values[3].int, values[2].int)
        }
        val series = root.getArray("series").map { element ->
            val values = element.array
            val genreIds = values[7].array.mapNotNull { index ->
                genres.getOrNull(index.int)?.id
            }.toSet()
            CatalogueSeries(
                title = values[1].string,
                altTitles = values[2].string,
                url = values[5].string,
                thumbnail150 = values[6].string,
                thumbnail285 = values[8].string,
                genreIds = genreIds,
                rating = values[9].string.toDoubleOrNull() ?: 0.0,
                updatedAt = values[4].long,
                addedAt = values[13].long,
                status = values[11].string,
                type = values[12].string,
            )
        }
        return Catalogue(genres, series)
    }

    private class Catalogue(
        val genres: List<CatalogueGenre>,
        val series: List<CatalogueSeries>,
    )

    private class CatalogueGenre(
        val name: String,
        val id: Int,
        val count: Int,
    )

    private class CatalogueSeries(
        val title: String,
        val altTitles: String,
        val url: String,
        val thumbnail150: String,
        val thumbnail285: String,
        val genreIds: Set<Int>,
        val rating: Double,
        val updatedAt: Long,
        val addedAt: Long,
        val status: String,
        val type: String,
    ) {
        val searchText = normalizeSearch("$title $altTitles")

        // Keep the path-style series URLs already stored in users' libraries.
        @Suppress("KeiUrlWithoutDomain")
        fun toSManga() = SManga(
            url = getUrlWithoutDomain(url),
            title = title,
            thumbnailUrl = thumbnail285.ifBlank { thumbnail150 },
        )
    }

    companion object {
        private const val PAGE_SIZE = 40
        private const val CATALOGUE_CACHE_BUCKET_MS = 300_000L
    }
}

private val COMBINING_DIACRITICS_REGEX = Regex("[\u0300-\u036f]")
private val APOSTROPHE_REGEX = Regex("['’`]")
private val NON_ALPHANUMERIC_REGEX = Regex("""[^\p{L}\p{N}]+""")
private val WHITESPACE_REGEX = Regex("""\s+""")

private fun normalizeSearch(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
    .replace(COMBINING_DIACRITICS_REGEX, "")
    .lowercase()
    .replace(APOSTROPHE_REGEX, "")
    .replace(NON_ALPHANUMERIC_REGEX, " ")
    .trim()
