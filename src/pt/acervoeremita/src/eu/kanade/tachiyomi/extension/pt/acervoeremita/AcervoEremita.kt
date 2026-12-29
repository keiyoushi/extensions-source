package eu.kanade.tachiyomi.extension.pt.acervoeremita

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class AcervoEremita : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3, 1.seconds)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/explore".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply {
                if (query.isNotBlank()) addQueryParameter("q", query.trim())
                filters.firstInstanceOrNull<SortFilter>()?.addTo(this)
                filters.firstInstanceOrNull<CategoryFilter>()?.addTo(this)
            }
            .build()
        val data = client.get(url, Fetch.DOCUMENT).extractNextJs<ExploreDto>()!!
        return MangasPage(data.works.map(WorkDto::toSManga), data.pagination.hasNext)
    }

    // Entries of the previous version have the site's old number as their url
    private val SManga.slug get() = memo.getStringOrNull("slug") ?: url

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/work/${manga.slug}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "work") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getDetails(manga) else manga },
        chapters = { if (fetchChapters) getChapters(manga.slug) else chapters },
    )

    private suspend fun getDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SManga(
            url = manga.url,
            title = document.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst("img[data-component$=__hero__cover]")?.absUrl("src"),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("[data-component$=__hero__description]")?.wholeText())
                .build(),
            genres = document.select("[data-component*=__hero__category__]").eachText(),
            stats = SManga.Stats(
                views = document.selectFirst("[data-component$=__hero__stats__views]")?.text()
                    ?.replace("mil", "K")?.replace("mi", "M")?.parseCount(),
            ),
            memo = manga.memo,
        )
    }

    private suspend fun getChapters(slug: String): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        var cursor: String? = null
        do {
            val url = "$baseUrl/api/work/chapters".toHttpUrl().newBuilder()
                .addQueryParameter("workSlug", slug)
                .addQueryParameter("limit", "80")
                .addQueryParameter("order", "desc")
                .apply { cursor?.let { addQueryParameter("cursor", it) } }
                .build()
            val data = client.get(url, Fetch.XHR).parseAs<ChapterListDto>()
            data.chapters.mapTo(chapters) { it.toSChapter(slug) }
            cursor = data.pagination.nextCursor
        } while (cursor != null)
        return chapters
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/work/${chapter.memo.getString("slug")}/read?chapter=${chapter.number}&page=1"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = getChapterUrl(chapter).toHttpUrl()
        val reader = client.get(url, Fetch.DOCUMENT).extractNextJs<ReaderDto>()!!
        return reader.pages.mapIndexed { index, page -> Page(index, imageUrl = url.resolve(page.imageUrl)!!.toString()) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/explore", Fetch.DOCUMENT).extractNextJs<ExploreDto>()!!.categories.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            data?.parseAs<List<CategoryDto>>()?.let(::CategoryFilter),
        ),
    )
}
