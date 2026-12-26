package eu.kanade.tachiyomi.extension.fr.yureiscan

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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class YureiScan : KeiSource() {

    // The series page lists every series at once
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = client.get("$baseUrl/manga_list", Fetch.DOCUMENT).asJsoup()
            .select("a.manga-card")
            .map { card ->
                SManga(
                    url = card.mangaUrl(),
                    title = card.selectFirst("h2")!!.text(),
                    thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
                )
            }
        return MangasPage(mangas, false)
    }

    // The home page only shows the last few releases
    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val mangas = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            .select("a.sortie-item")
            .map { release ->
                SManga(
                    url = release.mangaUrl(),
                    title = release.selectFirst(".sortie-title")!!.text(),
                    thumbnailUrl = release.selectFirst("img")?.absUrl("src"),
                )
            }
            .distinctBy { it.url }
        return MangasPage(mangas, false)
    }

    // The site dropped ".php" from its links: series keep the url they are saved with
    private fun Element.mangaUrl() = "/manga.php?id=" + absUrl("href").toHttpUrl().queryParameter("id")!!

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            // Adult series only come with this flag, which the site sets once the visitor confirms their age
            .addQueryParameter("adult", "1")
            .build()
        val mangas = client.get(url, Fetch.XHR).parseAs<List<SearchResultDto>>().map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host) return null
        val mangaPage = when (url.pathSegments.last()) {
            "manga.php", "manga" -> url
            "chapter.php", "chapter" -> {
                // A chapter link by slug only gives its series id in the og:url of its page
                val id = url.queryParameter("id")
                    ?: client.get(url, Fetch.DOCUMENT).asJsoup().pageId()
                    ?: return null
                "$baseUrl/manga.php?id=$id".toHttpUrl()
            }
            else -> return null
        }
        val document = client.get(mangaPage, Fetch.DOCUMENT).asJsoup()
        // A missing series answers 200 with a bare "Manga non trouvé."
        val id = document.pageId() ?: return null
        return document.toSManga("/manga.php?id=$id").apply { initialized = true }
    }

    private fun Document.pageId() = selectFirst("meta[property=og:url]")?.attr("content")?.toHttpUrlOrNull()?.queryParameter("id")

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters())
    }

    private fun Document.toSManga(url: String): SManga {
        // Labels like "Statut :"
        val info = select(".manga-info-list li").associate { it.selectFirst("strong")!!.text().removeSuffix(" :") to it.ownText() }
        val status = when (info["Statut"]?.lowercase()) {
            "en cours" -> SManga.Status.ONGOING
            "terminé" -> SManga.Status.COMPLETED
            "abandonné" -> SManga.Status.DROPPED
            "en pause" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        val genres = select(".genres-list .genre-tag").map { it.text() }
        return SManga(
            url = url,
            title = selectFirst("h1.manga-title")!!.text(),
            thumbnailUrl = selectFirst("img.manga-cover")?.absUrl("src"),
            artist = info["Artiste"].takeIf { it != UNKNOWN_NAME },
            author = info["Auteur"].takeIf { it != UNKNOWN_NAME },
            status = status,
            // Types like "Manga (One-Shot)"
            originalLanguage = comicTypeLanguage(info["Type"]?.substringBefore(" (")),
            contentRating = if ("Adulte" in genres) SManga.ContentRating.Adults else null,
            rating = SManga.Rating.of(
                selectFirst(".rating-avg-number")?.text()?.toDoubleOrNull(),
                max = 5,
                votes = selectFirst(".rating-avg-count")?.text()?.substringBefore(" ")?.toIntOrNull(),
            ),
            description = MarkdownDescription.Builder()
                .info(info["Type"])
                .description(selectFirst(".synopsis-section p"))
                .build(),
            genres = genres,
            extraInfo = listOf(SManga.ExtraInfo("Commencé le", info["Commencé le"])),
            stats = SManga.Stats(views = selectFirst(".views-badge")?.text()?.parseCount()),
            updateStrategy = if (status == SManga.Status.COMPLETED) UpdateStrategy.ONLY_FETCH_ONCE else UpdateStrategy.ALWAYS_UPDATE,
        )
    }

    private fun Document.toSChapters() = select("a.chapter-card").map { card ->
        SChapter(
            url = getUrlWithoutDomain(card.absUrl("href")),
            name = card.selectFirst(".chapter-number")!!.text(),
            dateUpload = DATE_FORMAT.tryParseDate(card.selectFirst(".chapter-date")?.text(), ZONE),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#pagesContainer img.page-image")
        .mapIndexed { i, img -> Page(i, imageUrl = img.absUrl("data-src").ifEmpty { img.absUrl("src") }) }

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
        private val ZONE = ZoneId.of("Europe/Paris")
        private const val UNKNOWN_NAME = "Inconnu"
    }
}
