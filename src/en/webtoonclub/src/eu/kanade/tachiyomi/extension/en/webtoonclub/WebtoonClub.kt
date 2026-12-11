package eu.kanade.tachiyomi.extension.en.webtoonclub

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.int
import keiyoushi.utils.intOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.ratingStars
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class WebtoonClub :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter("popular"), RatingFilter(preferences.rating)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter("latest"), RatingFilter(preferences.rating)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/webtoons".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        return getCards(url)
    }

    private suspend fun getCards(listUrl: HttpUrl): MangasPage {
        val document = client.get(listUrl, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("a[href^=/webtoon/]:has(img[data-cover])").map { element ->
            SManga.create().apply {
                this.url = element.absUrl("href").toHttpUrl().pathSegments[1]
                title = element.selectFirst("h3")!!.text()
                // The srcset's last entry is the full-size cover the series page shows
                thumbnailUrl = element.selectFirst("img[data-cover]")?.attr("srcset")?.substringAfterLast(", ")?.substringBefore(' ')
                    ?.let { listUrl.resolve(it)?.toString() }
            }
        }
        val hasNextPage = document.selectFirst("a[aria-label=Go to next page]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host) return MangasPage(emptyList(), false)
        val list = when (url.pathSegments[0]) {
            "webtoons" -> "$baseUrl/webtoons".toHttpUrl().newBuilder().apply {
                url.queryParameterNames.filter { it != "page" }.forEach { name -> url.queryParameterValues(name).forEach { addQueryParameter(name, it) } }
            }
            "genre", "author" -> {
                val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return MangasPage(emptyList(), false)
                "$baseUrl/webtoons".toHttpUrl().newBuilder().addQueryParameter(if (url.pathSegments[0] == "genre") "genres" else "author", slug)
            }
            else -> return super.getMangasByUrl(url, page)
        }
        return getCards(list.setQueryParameter("page", page.toString()).build())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "webtoon") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null

        return getMangaUpdate(
            manga = SManga.create().apply { this.url = slug },
            chapters = emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // The chapter list API takes the numeric id, found only on the series page
        val knownId = manga.memo[COMIC_ID]?.intOrNull
        val resolved = if (fetchChapters && knownId == null) getDetails(manga) else null
        return SMangaUpdate(
            manga = { resolved ?: if (fetchDetails) getDetails(manga) else manga },
            chapters = chapters@{
                if (!fetchChapters) return@chapters chapters
                val comicId = knownId ?: resolved!!.memo[COMIC_ID]!!.int
                client.get("$baseUrl/api/comics/$comicId/chapters", Fetch.XHR).parseAs<ChaptersDto>().chapters.map { it.toSChapter(manga.url) }
            },
        )
    }

    private suspend fun getDetails(manga: SManga): SManga = parseDetails(manga, client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())

    private fun parseDetails(manga: SManga, document: Document): SManga = manga.apply {
        val book = document.selectFirst("script[type=application/ld+json]")!!.data().parseAs<LdGraphDto>().graph.first { it.type == "Book" }
        title = document.selectFirst("h1")!!.text()
        thumbnailUrl = book.image
        author = book.author.joinToString { it.name }.ifEmpty { null }
        genres = (listOfNotNull(document.fact("Type")) + book.genre).distinct()
        status = when (document.fact("Status")?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        // The page's rating widget; JSON-LD only carries ratings with more votes
        val rating = document.extractNextJs<RatingDto> { it is JsonObject && "ratingAvg" in it && "ratingCount" in it }
            ?.takeIf { it.ratingCount > 0 }
            ?.let { "${ratingStars(it.ratingAvg.toDouble(), max = 5)} ${it.ratingAvg} (${it.ratingCount})" }
        // "None" is a placeholder in the site's alt title data
        val altTitles = book.alternateName.filterNot { it == "None" || it == title }.distinct()
        description = listOfNotNull(
            listOfNotNull(rating, document.fact("Released"), document.fact("Origin")).joinToString(" · ").ifEmpty { null },
            // The page's synopsis; JSON-LD has a reworded one, and none where the page shows a placeholder
            book.description?.let { document.selectFirst("p.whitespace-pre-line")?.wholeText()?.trim() },
            listOfNotNull(
                altTitles.joinToString(" · ").ifEmpty { null }?.let { "**Alt titles:** $it" },
                book.character.joinToString(" · ") { it.name }.ifEmpty { null }?.let { "**Characters:** $it" },
            ).joinToString("\n").ifEmpty { null },
        ).joinToString("\n\n").ifEmpty { null }
        memo = buildJsonObject { put(COMIC_ID, document.selectFirst("[data-comic-id]")!!.attr("data-comic-id").toInt()) }
    }

    private fun Document.fact(name: String) = selectFirst("dt:matchesOwn(^$name$) + dd")?.textOrNull()

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/webtoon/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().extractNextJs<ReaderChapterDto> {
            it is JsonObject && "images" in it && "comicId" in it
        }!!

        return reader.images.sortedBy { it.sortOrder }.mapIndexed { index, image ->
            Page(index, imageUrl = "$baseUrl/uploads/${image.filename}")
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/genres", Fetch.DOCUMENT).asJsoup()
        .select("a[href^=/genre/]:has(span[title])")
        .map { it.selectFirst("span")!!.text() to it.absUrl("href").toHttpUrl().pathSegments[1] }
        .sortedBy { it.first.lowercase() }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Pair<String, String>>>().orEmpty()

        return FilterList(
            buildList {
                add(SortFilter())
                add(StatusFilter())
                add(RatingFilter(preferences.rating))
                add(TypeFilter())
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = PREF_RATING
            title = "Content rating"
            summary = "Used for popular, latest and search. The Content rating filter overrides it.\nCurrent: %s"
            entries = RATING_OPTIONS.map { it.first }.toTypedArray()
            entryValues = RATING_OPTIONS.map { it.second }.toTypedArray()
            setDefaultValue("")
        }.let(screen::addPreference)
    }

    private val SharedPreferences.rating
        get() = getString(PREF_RATING, "")!!

    companion object {
        private const val PREF_RATING = "pref_rating"
        private const val COMIC_ID = "comicId"
    }
}
