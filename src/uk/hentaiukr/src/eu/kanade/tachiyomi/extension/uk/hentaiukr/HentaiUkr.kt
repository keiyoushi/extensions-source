package eu.kanade.tachiyomi.extension.uk.hentaiukr

import android.annotation.SuppressLint
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.long
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Clock

@Source
abstract class HentaiUkr : KeiSource() {

    override val supportsLatest: Boolean = false
    private var cachedMangaList: List<SManga>? = null
    private var cacheTimestamp: Long = 0L

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaList(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = fetchMangaList(page, query, filters)

    private suspend fun fetchMangaList(page: Int, query: String? = null, filters: FilterList? = null): MangasPage {
        val now = Clock.System.now().toEpochMilliseconds()
        val list = if (cachedMangaList != null && now - cacheTimestamp < 15 * 60 * 1000L) {
            cachedMangaList!!
        } else {
            client.get("$baseUrl/search/objects.json", Fetch.XHR)
                .parseAs<MangaList>()
                .toSManga(baseUrl)
                .sortedByDescending { it.memo["date"]?.long }
                .also {
                    cachedMangaList = it
                    cacheTimestamp = now
                }
        }

        val mutableList = if (!query.isNullOrBlank()) {
            val trimmedQuery = query.trim()
            list.filterTo(mutableListOf()) { comic ->
                comic.title.contains(trimmedQuery, ignoreCase = true) ||
                    comic.memo["eng"]?.stringOrNull?.contains(trimmedQuery, ignoreCase = true) == true
            }
        } else {
            list.toMutableList()
        }

        filters?.forEach { filter ->
            when (filter) {
                is TagsFilter -> {
                    filter.included?.let { included ->
                        mutableList.removeIf { manga -> !manga.genres.containsAll(included) }
                    }
                    filter.excluded?.let { excluded ->
                        mutableList.removeIf { manga -> manga.genres.any { genre -> genre in excluded } }
                    }
                }
                is TypeFilter -> {
                    filter.included?.let { included ->
                        mutableList.removeIf { manga -> manga.memo["type"]?.string !in included }
                    }
                    filter.excluded?.let { excluded ->
                        mutableList.removeIf { manga -> manga.memo["type"]?.string in excluded }
                    }
                }
                is FirstChapterFilter ->
                    if (filter.state) {
                        mutableList.removeIf { manga -> findNumber(manga.title) > 1f }
                    }
                else -> {}
            }
        }

        val pageManga = mutableList.drop((page - 1) * PAGINATION).take(PAGINATION)
        val hasNextPage = page * PAGINATION < mutableList.size

        return MangasPage(pageManga, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val path = url.pathSegments.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: return null
        if (url.host != baseUrl.toHttpUrl().host || path !in setOf("manga", "korean")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null

        return getMangaUpdate(SManga(title = "Title", url = "/$path/$slug/"), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    // 1 chapter = 1 manga. Opening manga page from chapter > 1 disrupts ordering
    // Because opened chapter are not in the list of chapters and must be added separately, at the top of the list
    @SuppressLint("KeiChapterSort")
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        // If chapter have ` [Р18+]` it might be parsed as chapter number.
        val title = document.selectFirst(".info .names #name-ukr")!!.text().replace(" [Р18+]", "")
        val cleanTitle = TITLE_SUFFIX_REGEX.replace(title, "")
        val chapterNumber = findNumber(title)
        val anyNumber = checkNumber(title)

        val newManga = SManga(
            title = cleanTitle,
            url = manga.url,
            thumbnailUrl = document.selectFirst(".cover img#img")?.absUrl("src"),
            genres = document.select(".tags a .name").map { it.text() },
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".info #about")?.text())
                .field("Рік виходу", document.selectFirst(".info #year")?.ownText())
                .field("Джерело", document.selectFirst(".info #sourse")?.ownText())
                .altTitles(
                    titles = document.selectFirst(".info .names #names-other")?.text()?.split("/").orEmpty(),
                    label = "Альтернативні назви",
                )
                .build(),
            contentRating = SManga.ContentRating.Adults,
            author = document.selectFirst(".info #author")?.ownText(),
        )

        val translator = document.selectFirst(".info #team a")?.text()

        val newChapters = buildList {
            // Current chapter are not in chapters list
            add(
                SChapter(
                    url = manga.url,
                    name = if (chapterNumber != -1f) {
                        "Розділ ${chapterNumber.toString().removeSuffix(".0")}"
                    } else {
                        if (!anyNumber) {
                            "Розділ 1"
                        } else {
                            title
                        }
                    },
                    chapterNumber = if (chapterNumber != -1f) {
                        chapterNumber
                    } else {
                        if (!anyNumber) {
                            1f
                        } else {
                            -1f
                        }
                    },
                    scanlators = listOfNotNull(translator),
                ),
            )
            document.select(".chapters .list a").mapNotNull { chapter ->
                val chapterUrl = chapter.absUrl("href").takeIf(String::isNotEmpty) ?: return@mapNotNull null
                val urlPath = chapterUrl.toHttpUrl().encodedPath
                val chapterTitle = chapter.selectFirst(".name")!!.text().replace(" [Р18+]", "")
                val chapterNumber = findNumber(chapterTitle)
                val anyNumber = checkNumber(chapterTitle)

                add(
                    SChapter(
                        url = urlPath,
                        name = if (chapterNumber != -1f) {
                            "Розділ ${chapterNumber.toString().removeSuffix(".0")}"
                        } else {
                            if (!anyNumber) {
                                "Розділ 1"
                            } else {
                                chapterTitle
                            }
                        },
                        chapterNumber = if (chapterNumber != -1f) {
                            chapterNumber
                        } else {
                            if (!anyNumber) {
                                1f
                            } else {
                                -1f
                            }
                        },
                        scanlators = listOfNotNull(translator),
                    ),
                )
            }
        }.sortedByDescending { it.chapterNumber }

        return SMangaUpdate(newManga, newChapters)
    }

    private fun findNumber(text: String) = NUMBER_REGEX.findAll(text).lastOrNull()?.value?.replace(",", ".")?.toFloatOrNull() ?: -1f
    private fun checkNumber(text: String) = NUMBER_REGEX.find(text) != null

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.url}vertical_reader.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".reader .page img").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }
    }

    override val supportsFilterFetching: Boolean = true

    override suspend fun fetchFilterData(): JsonElement {
        val data = client.get("$baseUrl/tags/tags.json", Fetch.XHR).parseAs<List<FilterElement>>()
        return data.map { "${it.name} (${it.count})" to it.name }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>()
        data?.parseAs<List<Pair<String, String>>>()?.let {
            if (it.isNotEmpty()) {
                filters.add(TagsFilter(it))
            }
        }
        filters.add(TypeFilter())
        filters.add(FirstChapterFilter())
        return FilterList(filters)
    }

    companion object {
        private const val PAGINATION = 30
        private val NUMBER_REGEX = """\b\d+(?:[.,]\d+)?\b""".toRegex()
        private val TITLE_SUFFIX_REGEX = """[-:,.]?\s+[-–—(\[|,\s]*(?:розділ|роз\.|додаток|номер|епізод|глава|день|том|частина|ч\.)?\s*[\d.,]+[])]?$""".toRegex(RegexOption.IGNORE_CASE)
    }
}
