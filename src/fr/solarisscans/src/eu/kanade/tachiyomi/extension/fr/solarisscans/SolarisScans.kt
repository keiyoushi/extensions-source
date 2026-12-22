package eu.kanade.tachiyomi.extension.fr.solarisscans

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class SolarisScans :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    private val hidePremium: Boolean
        get() = preferences.getBoolean(PREF_HIDE_PREMIUM, true)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_PREMIUM
            title = "Masquer les chapitres premium"
            summary = "Masquer les chapitres verrouillés en accès anticipé payant"
            setDefaultValue(true)
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = catalog(page, query = "", sort = "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = catalog(page, query = "", sort = "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "popular"
        val statuses = filters.firstInstanceOrNull<StatusFilter>()?.toUriParts().orEmpty()
        val origin = filters.firstInstanceOrNull<TypeFilter>()?.toUriPart().orEmpty()
        return catalog(page, query.trim(), sort, statuses, origin)
    }

    private suspend fun catalog(
        page: Int,
        query: String,
        sort: String,
        statuses: List<String> = emptyList(),
        origin: String = "",
    ): MangasPage {
        val url = "$baseUrl/manga/".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("q", query)
            }
            addQueryParameter("sort", sort)
            if (statuses.isNotEmpty()) {
                addQueryParameter("statuses", statuses.joinToString(","))
            }
            if (origin.isNotEmpty()) {
                addQueryParameter("origin", origin)
            }
            if (page > 1) {
                addQueryParameter("catalog_page", page.toString())
            }
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val mangas = document.select(".sd-results .sd-work").mapNotNull { element ->
            val titleElement = element.selectFirst(".sd-work__link") ?: return@mapNotNull null
            val title = element.selectFirst(".sd-work__content h3")?.text()
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val href = titleElement.absUrl("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SManga(
                title = title,
                url = getUrlWithoutDomain(href),
                thumbnailUrl = imageUrl(element.selectFirst(".sd-work__art img")),
            )
        }

        val nextPage = (page + 1).toString()
        val hasNextPage = document.select("a[href]").any {
            it.attr("abs:href").toHttpUrlOrNull()?.queryParameter("catalog_page") == nextPage
        }
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) {
            return null
        }
        if (url.pathSegments.getOrNull(0)?.lowercase() != "manga") {
            return null
        }
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return getMangaUpdate(
            SManga("/manga/$slug/", ""),
            emptyList(),
            true,
            false,
        ).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val updatedManga = if (fetchDetails) parseDetails(document) else manga
        val updatedChapters = if (fetchChapters) {
            require(document.selectFirst(".sw-chapters__grid") != null) { "Chapter list not found." }
            fetchAllChapters(document)
        } else {
            chapters
        }
        return SMangaUpdate(updatedManga, updatedChapters)
    }

    private fun parseDetails(document: Document) = SManga(
        url = getUrlWithoutDomain(document.location()),
        title = document.selectFirst("#sw-work-title")?.text()
            ?: error("Manga title not found: ${document.location()}"),
        thumbnailUrl = imageUrl(document.selectFirst(".sw-hero__poster img")),
        description = document.selectFirst(".sw-about__story")?.textOrNull()
            ?: document.selectFirst(".sw-hero__synopsis")?.textOrNull(),
        status = document.selectFirst(".sw-status")?.textOrNull().toStatus(),

        genres = document.select(".sw-hero__genres span:not(.sw-status)").eachText()
            .distinctBy { it.lowercase() },

    ).apply {
        val sideValue = { label: String ->
            document.select(".sw-about__facts div").firstOrNull {
                it.selectFirst("dt")?.text()?.equals(label, ignoreCase = true) == true
            }?.selectFirst("dd")?.textOrNull()
        }
        author = sideValue("Auteur")
        artist = sideValue("Artiste")
    }

    private fun String?.toStatus(): SManga.Status {
        val value = this?.lowercase().orEmpty()
        return when {
            "en cours" in value -> SManga.Status.ONGOING
            "termin" in value || "achev" in value -> SManga.Status.COMPLETED
            "pause" in value -> SManga.Status.ON_HIATUS
            "abandon" in value -> SManga.Status.DROPPED
            "annul" in value -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    private suspend fun fetchAllChapters(firstPage: Document): List<SChapter> = coroutineScope {
        val entries = parseChapters(firstPage).toMutableList()
        val nextPage = firstPage.selectFirst("[data-next-chapters]")?.attr("data-next-chapters")?.toIntOrNull()

        if (nextPage != null) {
            val workId = firstPage.selectFirst("[data-work-id]")?.attr("data-work-id")
                ?: error("Work ID not found.")
            val url = "$baseUrl/wp-json/solaris/v2/works/$workId/chapters/render?q=&order=desc&page="

            val next = client.get("$url$nextPage", Fetch.DOCUMENT).parseAs<Chapters>()
            val rest = (nextPage + 1..next.pages).map { page ->
                async { client.get("$url$page", Fetch.DOCUMENT).parseAs<Chapters>() }
            }.awaitAll()

            (listOf(next) + rest).forEach { entries += parseChapters(it.html.asJsoup(baseUrl)) }
        }

        entries.distinctBy { (chapter, _) -> chapter.url }
            .filter { (_, isPremium) -> !isPremium || !hidePremium }
            .map { (chapter, _) -> chapter }
    }

    private fun parseChapters(document: Document): List<Pair<SChapter, Boolean>> {
        return document.select("article.sw-chapter").mapNotNull { element ->
            val link = element.selectFirst(".sw-chapter__link") ?: return@mapNotNull null
            val href = link.absUrl("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val number = element.selectFirst(".sw-chapter__number")?.textOrNull()
                ?.removePrefix("Ch.")?.trim()
            val baseName = element.selectFirst(".sw-chapter__content h3")?.textOrNull()
                ?: return@mapNotNull null
            val isPremium = element.hasClass("is-premium")
            val chapter = SChapter(
                url = getUrlWithoutDomain(href),
                name = buildString {
                    if (isPremium) {
                        append("🔒 ")
                    }
                    append(baseName)
                },
            ).apply {
                number?.toFloatOrNull()?.let { chapterNumber = it }
            }
            chapter to isPremium
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()

        return document.select(".sr-page img").mapIndexed { index, img ->
            Page(index, url = chapterUrl, imageUrl = imageUrl(img))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(SortFilter(), StatusFilter(), TypeFilter())

    private fun imageUrl(element: Element?): String? {
        if (element == null) {
            return null
        }
        return element.absUrl("data-src")
            .ifBlank { element.absUrl("data-lazy-src") }
            .ifBlank { element.absUrl("data-cfsrc") }
            .ifBlank { element.absUrl("data-manga-src") }
            .ifBlank { element.absUrl("src") }
            .takeIf { it.isNotBlank() }
    }

    @Serializable
    private class Chapters(val html: String, val pages: Int)

    companion object {
        private const val PREF_HIDE_PREMIUM = "pref_hide_premium"
    }
}
