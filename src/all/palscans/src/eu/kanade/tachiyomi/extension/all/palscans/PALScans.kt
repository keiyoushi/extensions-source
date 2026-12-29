package eu.kanade.tachiyomi.extension.all.palscans

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseCount
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class PALScans : KeiSource() {

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "de", "pt-BR"),
        classLoader = this::class.java.classLoader!!,
    )

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter("popular")))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter("latest")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) {
                addPathSegment("search")
                addQueryParameter("q", query)
            } else {
                addPathSegment("browse")
                filters.filterIsInstance<SelectFilter>().forEach { filter ->
                    filter.value?.let { addQueryParameter(filter.parameter, it) }
                }
            }
            addQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("main article").map { card ->
            val link = card.selectFirst("div > a[href^=/series/]")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().pathSegments[1],
                title = link.text(),
                // Series without a cover have a data: placeholder
                thumbnailUrl = card.selectFirst("img[src^=http]")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("main a[href*=page=${page + 1}]") != null
        return MangasPage(mangas, hasNextPage)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        TypeFilter(),
        StatusFilter(),
        ChaptersFilter(),
        RatingFilter(),
        SortFilter(),
    )

    override fun getMangaUrl(manga: SManga) = localizedUrl(manga.url)

    override fun getChapterUrl(chapter: SChapter) = localizedUrl(chapter.url)

    private fun localizedUrl(path: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("series")
        .addPathSegments(path)
        .addQueryParameter("lang", lang)
        .build()
        .toString()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "series") return null
        if ((url.queryParameter("lang") ?: lang) != lang) return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getSeriesPage(slug).toSManga(slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getSeriesPage(manga.url)
        val chapterList = document.extractNextJs<ChapterListDto> {
            it is JsonObject && "seriesSlug" in it && it["chapters"] is JsonArray
        }!!
        return SMangaUpdate(document.toSManga(manga.url), chapterList.toSChapters(lang, intl["chapter"]))
    }

    private suspend fun getSeriesPage(slug: String) = client.get(localizedUrl(slug), Fetch.DOCUMENT).asJsoup()

    private fun Document.toSManga(slug: String): SManga {
        val badges = select("h1 + div > span").eachText()
        val type = badges.getOrNull(0)
        return SManga(
            url = slug,
            title = selectFirst("h1")!!.text(),
            altTitles = select("aside div:containsOwn(Alternative titles) + ul > li").eachText(),
            thumbnailUrl = selectFirst("aside img[src^=http]")?.absUrl("src"),
            author = facts("Author").joinToString().ifEmpty { null },
            artist = facts("Artist").joinToString().ifEmpty { null },
            description = MarkdownDescription.Builder()
                .description(selectFirst("main section p:has(+ dialog)"), keepNewlines = true)
                .build(),
            genres = listOfNotNull(type),
            status = when (badges.getOrNull(1)) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                "Cancelled" -> SManga.Status.CANCELLED
                "Dropped" -> SManga.Status.DROPPED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            rating = SManga.Rating.of(
                value = stat("ratings")?.toDoubleOrNull(),
                max = 10,
                votes = selectFirst("aside span:containsOwn(ratings)")?.text()?.substringBefore(" ")?.parseCount(),
            ),
            stats = SManga.Stats(followers = stat("Bookmarks")?.parseCount()),
            extraInfo = listOf(
                SManga.ExtraInfo(intl["translator"], facts("Translator")),
                SManga.ExtraInfo(intl["scanlation"], select("dt:containsOwn(Scanlation) + dd > a").eachText()),
                SManga.ExtraInfo(intl["released"], facts("Released")),
            ),
        )
    }

    private fun Document.facts(label: String) = select("dt:containsOwn($label) + dd").eachText()

    private fun Document.stat(label: String) = selectFirst("aside span:has(+ span:containsOwn($label))")?.text()

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getSeriesPage(manga.url)
        .select("section[aria-labelledby=recommended-title] li > a")
        .map { card ->
            SManga(
                url = card.absUrl("href").toHttpUrl().pathSegments[1],
                title = card.selectFirst("span")!!.text(),
                thumbnailUrl = card.selectFirst("img[src^=http]")?.absUrl("src"),
            )
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).extractNextJs<ReaderDto> {
            it is JsonObject && "chapter" in it && "pages" in it
        }!!
        val base = baseUrl.toHttpUrl()
        return reader.pages.mapIndexed { index, page ->
            Page(index, imageUrl = base.resolve(page.url)!!.toString())
        }
    }
}
