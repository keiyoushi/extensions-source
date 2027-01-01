package eu.kanade.tachiyomi.extension.en.templescan

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Source
abstract class TempleScan :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy {
        edit().remove("pref_rsc_keys").remove("pref_rsc_key_table").apply()
    }

    override fun OkHttpClient.Builder.configureClient() = apply {
        cronet()
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(OrderFilter("views")))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList(OrderFilter("update")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/comics".toHttpUrl().newBuilder().apply {
            filters.firstInstanceOrNull<StatusFilter>()?.selected?.let { addQueryParameter("status", it) }
            filters.firstInstanceOrNull<OrderFilter>()?.selected?.let { addQueryParameter("sort", it) }
            query.trim().takeIf { it.isNotEmpty() }?.let { addQueryParameter("search", it) }
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        return MangasPage(
            mangas = document.select("a[data-catalog-card]").mapNotNull(::cardToManga),
            hasNextPage = document.select("nav a").any { it.text() == "Next page" },
        )
    }

    private fun cardToManga(card: Element): SManga? {
        val url = card.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return null
        val title = card.selectFirst("h3")?.text()?.takeIf { it.isNotEmpty() } ?: return null
        return SManga(url, title, thumbnailUrl = card.selectFirst("img")?.absUrl("src"))
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "comic") {
            return null
        }

        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val document = client.get("$baseUrl/comic/$slug", Fetch.DOCUMENT).asJsoup()
        return parseDetails(parseSeries(document, slug), "/comic/$slug").apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.trimEnd('/').substringAfterLast('/')
        val series = fetchSeries(slug)
        return SMangaUpdate(parseDetails(series, manga.url), parseChapters(series, slug))
    }

    private suspend fun fetchSeries(slug: String) = parseSeries(
        client.get("$baseUrl/comic/$slug", Fetch.DOCUMENT).asJsoup(),
        slug,
    )

    private fun parseSeries(document: Document, slug: String): SeriesDetail {
        val series = document.extractNextJs<SeriesDetail> { element ->
            element is JsonObject &&
                (element["description"] as? JsonPrimitive)?.isString == true &&
                element["Chapter"] is JsonArray &&
                (element["series_slug"] as? JsonPrimitive)?.content == slug
        }
        return series ?: throw IOException("Series data not found for $slug")
    }

    private fun parseDetails(series: SeriesDetail, url: String): SManga {
        val tags = series.tagSeries.map { it.tag.name }
        val adult = series.adult || "+18" in tags
        return SManga(
            url = url,
            title = series.title,
            thumbnailUrl = nextImageUrl(series.thumbnail),
            author = series.author
                ?.split('|')?.map(String::trim)?.filter(String::isNotEmpty)?.joinToString()?.ifEmpty { null },
            status = parseStatus(series.status),
            contentRating = if (adult) SManga.ContentRating.Adults else null,
            genres = buildList {
                if (adult) add("Adult")
                addAll(tags.filterNot { it == "+18" })
            },
            description = MarkdownDescription.Builder().description(series.description).build(),
            stats = SManga.Stats(views = series.totalViews),
            extraInfo = listOf(
                SManga.ExtraInfo("Studio", series.studio),
                SManga.ExtraInfo("Released", series.releaseYear),
            ),
            altTitles = series.alternativeNames
                ?.split('|')?.map(String::trim)?.filter(String::isNotEmpty)
                .orEmpty(),
        )
    }

    // Direct media URLs answer 403; the site's image endpoint serves them
    private fun nextImageUrl(thumbnail: String?): String? = thumbnail?.let { url ->
        "$baseUrl/_next/image".toHttpUrl().newBuilder()
            .addQueryParameter("url", url)
            .addQueryParameter("w", "384")
            .addQueryParameter("q", "75")
            .build()
            .toString()
    }

    private fun parseChapters(series: SeriesDetail, slug: String): List<SChapter> {
        val hideLocked = preferences.getBoolean(PREF_HIDE_LOCKED_CHAPTERS, true)
        val now = Clock.System.now()
        return series.chapters.mapNotNull { chapter ->
            val createdAt = Instant.tryParse(chapter.createdAt)
            // Early access chapters unlock 24 hours after release
            val unlockAt = Instant.fromEpochMilliseconds(createdAt + EARLY_ACCESS.inWholeMilliseconds)
            val locked = chapter.price > 0 && unlockAt > now
            if (locked && hideLocked) return@mapNotNull null

            SChapter(
                url = "/comic/$slug/${chapter.slug}",
                name = chapter.title?.takeIf { it.isNotBlank() }?.let { "${chapter.name}: $it" } ?: chapter.name,
                dateUpload = createdAt,
                contentAccess = if (locked) {
                    SChapter.ContentAccess.Scheduled(unlockAt)
                } else {
                    SChapter.ContentAccess.Open
                },
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        val token = document.extractNextJs<ReaderPage> { element ->
            element is JsonObject &&
                (element["token"] as? JsonPrimitive)?.isString == true &&
                (element["chapterName"] as? JsonPrimitive)?.isString == true
        }?.token
        // Early access chapters have no reader token on their page
        if (token == null) return emptyList()

        val apiUrl = "$baseUrl/api/chapter-images".toHttpUrl().newBuilder()
            .addQueryParameter("t", token)
            .build()
        return client.get(apiUrl, Fetch.XHR.from(chapterUrl))
            .parseAs<ChapterImages>()
            .images
            .mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_LOCKED_CHAPTERS
            title = "Hide locked chapters"
            summary = "Hide early access chapters that require a subscription to read now. " +
                "If disabled, they are shown with their unlock time and become readable once it unlocks."
            setDefaultValue(true)
        }.also(screen::addPreference)
    }

    companion object {
        private const val PREF_HIDE_LOCKED_CHAPTERS = "pref_hide_locked_chapters"
        private val EARLY_ACCESS = 24.hours
    }
}
