package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

@Source
abstract class MangasOriginesFr : KeiSource() {
    override val altTitlesHeading = "Autres titres"

    override suspend fun getPopularMangaList(page: Int) = getCatalogue().getPage(page, "populaire")

    override suspend fun getLatestMangaList(page: Int) = getCatalogue().getPage(page, "recents")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val catalogue = getCatalogue()
        val words = query.toSearchKey().split(SPACES_REGEX).filter(String::isNotEmpty)
        val types = filters.firstInstance<TypeFilter>().checked
        val genreFilter = filters.firstInstanceOrNull<GenreFilter>()
        val genreSlugs = catalogue.genreSlugs
        val included = genreFilter?.included.orEmpty().map(genreSlugs::indexOf).filter { it >= 0 }
        val excluded = genreFilter?.excluded.orEmpty().map(genreSlugs::indexOf).filter { it >= 0 }
        val completed = filters.firstInstance<StatusFilter>().selected
        val chapterCount = filters.firstInstance<ChapterCountFilter>().selected
        val rating = filters.firstInstance<RatingFilter>().selected

        val entries = catalogue.comics.filter { entry ->
            (types.isEmpty() || catalogue.types.getOrNull(entry.type) in types) &&
                entry.genres.containsAll(included) &&
                excluded.none { it in entry.genres } &&
                (completed == null || (entry.completed == 1) == completed) &&
                (chapterCount == null || entry.chapterCount in chapterCount) &&
                entry.rating >= rating &&
                "${entry.title} ${entry.altNames}".toSearchKey().let { key -> words.all { it in key } }
        }

        return catalogue.getPage(page, filters.firstInstance<SortFilter>().selected, entries)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") !in HOSTS || url.pathSegments.firstOrNull() !in PATHS) return null

        val slug = url.encodedPath.pathSegments().firstOrNull() ?: return null

        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.toMangaSlug()
        val series = getSeries(manga).series
        val baseHttpUrl = baseUrl.toHttpUrl()

        return SMangaUpdate(
            series.toSManga(manga.url, baseHttpUrl),
            series.chapters.map { it.toSChapter(slug, baseHttpUrl) },
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getSeries(manga).relatedComics(baseUrl.toHttpUrl())

    private suspend fun getSeries(manga: SManga) = client.get("$baseUrl/wp/fiche/${manga.url.toMangaSlug()}", Fetch.XHR.from(getMangaUrl(manga)))
        .parseAs<SeriesResponseDto>()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url.toMangaSlug()}/"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url.toChapterSlug()}/"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val baseHttpUrl = baseUrl.toHttpUrl()

        return client.get("$baseUrl/wp/chapitre/${chapter.url.toChapterSlug()}", Fetch.XHR.from(getChapterUrl(chapter)))
            .parseAs<ReaderDto>()
            .pages
            .mapIndexed { index, page -> Page(index, imageUrl = baseHttpUrl.resolve(page.url)!!.toString()) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = getCatalogue().comicGenres
        .sortedWith(compareBy<GenreDto, String>(frenchCollator()) { it.name })
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            TypeFilter(),
            data?.let { GenreFilter(it.parseAs()) },
            StatusFilter(),
            ChapterCountFilter(),
            RatingFilter(),
            SortFilter(),
        ),
    )

    // The site loads its whole catalogue at once, then sorts, filters and searches it in the browser
    private suspend fun getCatalogue() = client.get("$baseUrl/wp/oeuvres", Fetch.XHR).parseAs<CatalogueDto>()

    private fun CatalogueDto.getPage(page: Int, sort: String, entries: List<EntryDto> = comics): MangasPage {
        val baseHttpUrl = base.toHttpUrl()
        val sorted = entries.sortedWith(
            when (sort) {
                "populaire" -> compareByDescending<EntryDto> { it.weekViews }.thenByDescending { it.views }
                "notes" -> compareByDescending<EntryDto> { it.rating }.thenByDescending { it.views }
                "az" -> compareBy<EntryDto, String>(frenchCollator()) { it.title }
                else -> compareByDescending<EntryDto> { it.updatedAt }
            },
        )

        return MangasPage(
            sorted.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE).map { it.toSManga(baseHttpUrl) },
            hasNextPage = sorted.size > page * PAGE_SIZE,
        )
    }

    // Same order as the site's A to Z sort: French, ignoring case and accents
    private fun frenchCollator() = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

    // Same key as the site's search: lowercase, without accents, apostrophes as spaces
    private fun String.toSearchKey() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
        .replace(DIACRITICS_REGEX, "")
        .replace(APOSTROPHES_REGEX, " ")

    private fun String.pathSegments(): List<String> {
        val path = if (startsWith("http")) toHttpUrl().encodedPath else this

        return path.substringBefore('?')
            .substringBefore('#')
            .split('/')
            .filter { it.isNotBlank() && it !in PATHS }
    }

    private fun String.toMangaSlug(): String = pathSegments().first()

    private fun String.toChapterSlug(): String = pathSegments().take(2).joinToString("/")

    companion object {
        private const val PAGE_SIZE = 36

        // The former domain and its paths are still in shared links and in entries saved by older versions
        private val HOSTS = setOf("mangaskai.com", "mangas-origines.fr")
        private val PATHS = setOf("manga", "oeuvre", "catalogues")
        private val SPACES_REGEX = Regex("""\s+""")
        private val DIACRITICS_REGEX = Regex("""\p{Mn}+""")
        private val APOSTROPHES_REGEX = Regex("[’']")
    }
}
