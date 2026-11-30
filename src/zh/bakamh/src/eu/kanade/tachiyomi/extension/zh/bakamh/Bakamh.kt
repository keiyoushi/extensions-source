package eu.kanade.tachiyomi.extension.zh.bakamh

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Bakamh : MadaraNoAjax() {
    override val mangaSubString = "manhwa"
    override val genreDirectory = "genre"

    override val chapterDateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(2) // Site answers 429 during library updates
    }

    override fun archiveSelector() = "article.mkjp-sr__item"
    override val archiveUrlSelector = ".mkjp-sr__title a"

    // Series paths are /manhwa/<post id>/
    override fun Element.postId() = selectFirst(archiveUrlSelector)?.attr("abs:href")?.toHttpUrlOrNull()?.pathSegments?.getOrNull(1)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = searchUrlBuilder(page, query).apply {
            filters.firstInstanceOrNull<GenreFilter>()?.state?.filter { it.state }?.forEach { addQueryParameter("genre[]", it.slug) }
            filters.firstInstanceOrNull<GenreConditionFilter>()?.let { addQueryParameter("op", it.value()) }
            filters.firstInstanceOrNull<AuthorFilter>()?.let { addQueryParameter("author", it.state.trim()) }
            filters.firstInstanceOrNull<StatusFilter>()?.state?.filter { it.state }?.forEach { addQueryParameter("status[]", it.value) }
            filters.firstInstanceOrNull<TagFilter>()?.let { filter ->
                addQueryParameter("tags", filter.state.split(',', '，').map(String::trim).filter(String::isNotEmpty).joinToString(","))
            }
            filters.firstInstanceOrNull<TagConditionFilter>()?.let { addQueryParameter("tag_op", it.value()) }
            filters.firstInstanceOrNull<SortFilter>()?.value()?.takeIf(String::isNotEmpty)?.let { addQueryParameter(orderQueryParameter, it) }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseArchive(document), document.selectFirst(nextPageSelector()) != null)
    }

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get(searchUrlBuilder(1, "").build(), Fetch.DOCUMENT).asJsoup()
        // Each genre checkbox is followed by its label
        return document.select("input[name='genre[]']").map { input ->
            val slug = input.attr("value")
            GenreRoute(input.nextElementSibling()!!.text(), slug, "/$genreDirectory/$slug/")
        }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreRoute>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter())
                if (genres.isNotEmpty()) {
                    add(GenreFilter(genres))
                    add(GenreConditionFilter())
                }
                add(AuthorFilter())
                add(StatusFilter())
                add(Filter.Separator())
                add(Filter.Header("标签以逗号分隔，最多 10 个"))
                add(TagFilter())
                add(TagConditionFilter())
            },
        )
    }

    override val mangaDetailsSelectorTitle = "h1.mkjp-mh__title"
    override val altNameSelector = ".mkjp-mh__alt"
    override val mangaDetailsSelectorAuthor = ".mkjp-mh__by a"
    override val mangaDetailsSelectorThumbnail = ".mkjp-mh__cover img"
    override val mangaDetailsSelectorStatus = ".mkjp-mh__badge"
    override val mangaDetailsSelectorGenre = ".mkjp-mh__genres a"
    override val mangaDetailsSelectorDescription = ".mkjp-summary__text"

    override val completedStatus = arrayOf("完结")
    override val hiatusStatus = arrayOf("休刊")
    override val cancelledStatus = arrayOf("停刊")

    // Site keeps renaming the chapter <li> class, so match the list structure instead
    override fun chapterListSelector() = "ul.version-chap > li"

    // Each row also links its thumbnail to the chapter
    override val chapterUrlSelector = "a:not(:has(img))"

    override val chapterDateSelector = "span.chapter-release-date i"

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = super.fetchMangaUpdate(
        manga.apply {
            url = url.lowercase()
        },
        chapters,
        fetchDetails,
        fetchChapters,
    )

    override fun getChapterUrl(chapter: SChapter): String {
        val url = super.getChapterUrl(chapter)
        // Chapters stored before the move to /manhwa/<post id>/
        if (url.toHttpUrl().pathSegments.first() == "manga") error("请刷新章节列表")
        return url
    }

    override fun parsePages(document: Document): List<Page> {
        document.selectFirst(".mkjp-ea-lock__title")?.let { title ->
            val needsLogin = document.selectFirst(".mkjp-ea-lock [data-target='#form-login']") != null
            error(if (needsLogin) "需在 WebView 中登录，账号有封禁风险" else title.text())
        }
        document.selectFirst(".mkjp-tool-warning")?.let { error(it.text()) }
        return super.parsePages(document)
    }
}
