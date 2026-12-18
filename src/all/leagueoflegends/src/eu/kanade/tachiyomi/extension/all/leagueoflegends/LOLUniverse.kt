package eu.kanade.tachiyomi.extension.all.leagueoflegends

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
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.Headers
import kotlin.time.Instant

@Source
abstract class LOLUniverse : KeiSource() {

    private val siteLang: String
        get() = baseUrl.substringAfter("leagueoflegends.com/").substringBefore("/comic/")

    override val supportsLatest = false

    override fun Headers.Builder.configureHeaders() = set("Origin", UNIVERSE_URL).set("Referer", "$UNIVERSE_URL/")

    override suspend fun getPopularMangaList(page: Int): MangasPage = client.get("$MEEPS_URL/$siteLang/comics/index.json", Fetch.XHR)
        .parseAs<LOLHub>()
        .mapNotNull {
            SManga.create().apply {
                title = it.title ?: return@mapNotNull null
                url = it.toString()
                description = it.description!!.clean()
                thumbnailUrl = it.background.toString()
                genres = it.subtitle?.let { subtitle -> listOf(subtitle) } ?: it.champions?.map { champion -> champion.toString() }.orEmpty()
            }
        }.run { MangasPage(this, false) }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getPopularMangaList(page).filter(query)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = manga,
        chapters = {
            if (!fetchChapters) {
                chapters
            } else if ('/' !in manga.url) {
                val issues = client.get("$MEEPS_URL/$siteLang/comics/${manga.url}/index.json", Fetch.XHR).parseAs<LOLIssues>()
                coroutineScope {
                    issues.map {
                        async {
                            SChapter.create().apply {
                                name = it.title!!
                                url = it.toString()
                                chapterNumber = it.index ?: -1f
                                dateUpload = fetchDate()
                            }
                        }
                    }.awaitAll()
                }
            } else {
                listOf(
                    SChapter.create().apply {
                        url = manga.url
                        name = "One Shot"
                        chapterNumber = 0f
                        dateUpload = fetchDate()
                    },
                )
            }
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchPages(chapter).mapIndexed { idx, img ->
        Page(idx, imageUrl = img.toString())
    }

    private suspend fun fetchPages(chapter: SChapter) = client.get("$COMICS_URL/$siteLang/${chapter.url}/index.json", Fetch.XHR).parseAs<LOLPages>()

    // The chapter date is only available in the page list
    private suspend fun SChapter.fetchDate() = Instant.tryParse(fetchPages(this).date)

    private fun String.clean() = replace("</p> ", "</p>").replace("</p>", "\n").replace("<p>", "")

    private fun MangasPage.filter(query: String) = copy(
        mangas.filter {
            it.title.contains(query, true) ||
                it.genres.any { genre -> genre.contains(query, true) }
        },
    )

    companion object {
        private const val UNIVERSE_URL = "https://universe.leagueoflegends.com"

        private const val MEEPS_URL = "https://universe-meeps.leagueoflegends.com/v1"

        private const val COMICS_URL = "https://universe-comics.leagueoflegends.com/comics"
    }
}
