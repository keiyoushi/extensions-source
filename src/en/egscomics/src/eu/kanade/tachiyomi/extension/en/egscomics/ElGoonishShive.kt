package eu.kanade.tachiyomi.extension.en.egscomics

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
import keiyoushi.utils.tryParseDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ElGoonishShive : KeiSource() {

    override val supportsLatest = false

    private val dateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val manga = listOf(
            SManga.create().apply {
                title = name
                artist = "Dan Shive"
                author = artist
                status = SManga.Status.ONGOING
                url = "/comic/archive"
                description = "El Goonish Shive is a comic about a group of teenagers who face " +
                    "both real life and bizarre, supernatural situations. \n\n" +
                    "It is a comedy mixed with drama and is recommended for audiences thirteen " +
                    "and older."
                thumbnailUrl =
                    "https://static.tumblr.com/8cee5e83d26a8a96ad5e51b67f2e340e/j8ipbno/fXFoj0zh9/tumblr_static_1f2fhwjyya74gsgs888g8k880.png"
                initialized = true
            },
            SManga.create().apply {
                title = "$name: NewsPaper"
                artist = "Dan Shive"
                author = artist
                status = SManga.Status.ONGOING
                url = "/egsnp/archive"
                description = "El Goonish Shive is a comic about a group of teenagers who face " +
                    "both real life and bizarre, supernatural situations. \n\n" +
                    "It is a comedy mixed with drama and is recommended for audiences thirteen " +
                    "and older. \n\n" +
                    "EGS:NP is a subsection with short stories that generally aren't canon " +
                    "unless stated"
                thumbnailUrl =
                    "https://static.tumblr.com/8cee5e83d26a8a96ad5e51b67f2e340e/j8ipbno/fXFoj0zh9/tumblr_static_1f2fhwjyya74gsgs888g8k880.png"
                initialized = true
            },
            SManga.create().apply {
                title = "$name Sketchbook"
                artist = "Dan Shive"
                author = artist
                status = SManga.Status.ONGOING
                url = "/sketchbook/archive"
                description = "El Goonish Shive is a comic about a group of teenagers who face " +
                    "both real life and bizarre, supernatural situations. \n\n" +
                    "It is a comedy mixed with drama and is recommended for audiences thirteen " +
                    "and older. \n\n" +
                    "The Sketchbook section is full of one-shot gags, sketches, comics that " +
                    "don't fit elsewhere."
                thumbnailUrl =
                    "https://static.tumblr.com/8cee5e83d26a8a96ad5e51b67f2e340e/j8ipbno/fXFoj0zh9/tumblr_static_1f2fhwjyya74gsgs888g8k880.png"
                initialized = true
            },
        )

        return MangasPage(manga, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage = MangasPage(emptyList(), false)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchChapters) return SMangaUpdate(manga, chapters)

        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val chapterList = document.select("select[name=comic] option[value~=^(comic|egsnp|sketchbook)]").map { element ->
            SChapter.create().apply {
                chapterNumber = element.previousElementSiblings().size.toFloat()
                setUrlWithoutDomain("/" + element.attr("value"))
                name = element.text().split(" - ", limit = 2).last()
                dateUpload = dateFormat.tryParseDate(element.text().split(" - ", limit = 2).first())
            }
        }.reversed()

        return SMangaUpdate(manga, chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("#cc-comic").mapIndexed { i, element ->
            Page(i, imageUrl = element.absUrl("src"))
        }
    }
}
