package eu.kanade.tachiyomi.extension.es.ragnascans

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.answerWebShield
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import kotlin.io.encoding.Base64

@Source
abstract class RagnaScans : KeiSource() {
    // Limit to 1 request per second to prevent HTTP 429 on parallel manga update fetches
    override fun OkHttpClient.Builder.configureClient() = rateLimit(1) {
        it.host == baseUrl.toHttpUrl().host &&
            when (it.pathSegments.firstOrNull()) {
                "manga", "manga.php" -> true
                else -> false
            }
    }.answerWebShield("No se pudo pasar la verificación anti-bots del sitio") { client }

    private val dateFormat = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("d MMMM, yyyy")
        .toFormatter(Locale.forLanguageTag("es"))
        .withZone(ZoneId.of("UTC"))

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/directorio.php?page=$page&orden=vistas&q=", Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/directorio.php?page=$page&orden=actualizado&q=", Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document)
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select(".mod-grid .mod-card").map { element ->
            SManga(
                url = element.absUrl("href").toHttpUrl().run { listOfNotNull(encodedPath, query).joinToString("?") },
                title = element.selectFirst(".mod-card-title")!!.text(),
                thumbnailUrl = element.selectFirst(".mod-card-cover")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst(".mod-pg-btn:contains(Sig)") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/directorio.php".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("q", query)

            filters.firstInstanceOrNull<GenreFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("generos[]", it.value) }

            filters.firstInstanceOrNull<StatusFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("estado[]", it.value) }

            filters.firstInstanceOrNull<TypeFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("tipo[]", it.value) }

            filters.firstInstanceOrNull<SortFilter>()?.let {
                addQueryParameter("orden", it.selectedValue)
            }
        }.build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val pageUrl = when (url.pathSegments.first()) {
            "manga.php" -> url.takeIf { it.queryParameter("id") != null }
            "manga", "leer" -> url.pathSegments.getOrNull(1)?.ifEmpty { null }?.let { "$baseUrl/manga/$it".toHttpUrl() }
            else -> null
        } ?: return null

        val document = client.get(pageUrl, Fetch.DOCUMENT).asJsoup()
        val mangaId = document.selectFirst("[data-manga-id]")!!.attr("data-manga-id")

        return parseMangaDetails(document, "/manga.php?id=$mangaId").apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document, manga.url), parseChapterList(document))
    }

    override fun getMangaUrl(manga: SManga): String {
        // manga.php 301s to slug, memo skips request
        return manga.memo.getStringOrNull("slug")?.let { "$baseUrl/manga/$it" } ?: super.getMangaUrl(manga)
    }

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val metadata = document.select(".meta-table .meta-row")
            .associate { it.selectFirst(".meta-label")!!.text().lowercase() to it.selectFirst(".meta-value")!! }

        return SManga(
            url = url,
            title = document.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst(".cover-wrapper img")?.absUrl("src"),
            artist = document.credit("Ilustrador:"),
            author = document.credit("Autor:"),
            status = when (metadata["estado"]?.text()?.lowercase()) {
                "emision", "en emisión", "en emision" -> SManga.Status.ONGOING
                "finalizado" -> SManga.Status.COMPLETED
                "hiatus", "pausado" -> SManga.Status.ON_HIATUS
                "cancelado" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(metadata["tipo"]?.text()),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#sinopsisWrapper p"))
                .build(),
            genres = metadata["géneros"]?.select("a")?.map { it.text() }.orEmpty(),
            stats = SManga.Stats(followers = document.selectFirst("#btnSeguirCount")?.text()?.parseCount()),
            memo = buildJsonObject {
                // Memo slug to skip 301
                document.location().toHttpUrl().encodedPathSegments
                    .takeIf { it.first() == "manga" }
                    ?.let { put("slug", it[1]) }
            },
        )
    }

    // The site writes "Desconocido" when it doesn't know who made the series.
    private fun Document.credit(label: String): String? = selectFirst(".flex.flex-wrap.items-center.gap-x-3 span:contains($label)")
        ?.text()
        ?.substringAfter(label)
        ?.trim()
        ?.takeUnless { it == "Desconocido" }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("#chaptersContainer .chapter-item")
        // Filter out premium/locked chapters
        .filterNot { it.hasClass("locked-neon") || it.selectFirst(".ph-lock-key") != null }
        .map { element ->
            SChapter(
                url = element.absUrl("href").toHttpUrl().run { listOfNotNull(encodedPath, query).joinToString("?") },
                name = element.selectFirst(".chapter-item-title h4")!!.text().removeSuffix(".00"),
                number = element.attr("data-chapter-number").toDoubleOrNull(),
                dateUpload = dateFormat.tryParseDate(element.selectFirst(".chapter-item-date")?.text()),
                stats = SChapter.Stats(views = element.selectFirst(".chapter-item-meta span")?.text()?.parseCount()),
            )
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("#pagesContainer .page-container img").mapIndexedNotNull { index, img ->
            val dataVerify = img.attr("data-verify")

            if (dataVerify.isNotEmpty()) {
                try {
                    val decodedBytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(dataVerify)
                    val reversedUrl = decodedBytes.decodeToString().reversed()
                    Page(index, imageUrl = baseUrl.toHttpUrl().resolve(reversedUrl)!!.toString())
                } catch (_: Exception) {
                    null
                }
            } else {
                val src = img.absUrl("src")
                if (src.isNotEmpty() && !src.startsWith("data:image")) {
                    Page(index, imageUrl = src)
                } else {
                    null
                }
            }
        }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        GenreFilter(),
        StatusFilter(),
        TypeFilter(),
        Filter.Separator(),
        SortFilter(),
    )
}
