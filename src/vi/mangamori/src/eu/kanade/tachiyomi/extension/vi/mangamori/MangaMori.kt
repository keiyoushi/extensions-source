package eu.kanade.tachiyomi.extension.vi.mangamori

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class MangaMori : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(ImageInterceptor())
        rateLimit(3)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("a.group.block.h-full[href^=/truyen/]")
            .mapNotNull { card ->
                val titleElement = card.selectFirst("h3") ?: return@mapNotNull null
                val href = card.attr("href")
                val slug = href.substringAfter("/truyen/").substringBefore('/').takeIf(String::isNotBlank)
                    ?: return@mapNotNull null

                SManga(
                    url = slug,
                    title = titleElement.text(),
                    thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
                    author = titleElement.nextElementSibling()?.text(),
                )
            }
            .distinctBy(SManga::url)
        return MangasPage(mangas, false)
    }

    // ============================== Latest ================================

    override val supportsLatest = false

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(emptyList(), false)

    // ============================== Search ================================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        if (page > 1 || query.isBlank()) return MangasPage(emptyList(), false)

        val url = "$baseUrl/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<SearchResponse>()
        return MangasPage(result.data.map(SearchComic::toSManga), false)
    }

    // ============================== Details ===============================

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/truyen/${manga.url.substringAfterLast('/')}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/truyen/${chapter.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
        val document = client.get("$baseUrl/truyen/$slug", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, slug)?.apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.substringAfterLast('/')
        val document = if (fetchDetails || fetchChapters) {
            client.get("$baseUrl/truyen/$slug", Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }
        val details = if (document != null && fetchDetails) parseMangaDetails(document, slug) else null

        return SMangaUpdate(
            manga = { details ?: manga },
            chapters = {
                if (fetchChapters && document != null) {
                    val chapterPayload = document.extractNextJs<ChapterPayload> { element ->
                        element is JsonObject && "chapters" in element && "rawChapters" in element
                    }
                    chapterPayload?.toSChapterList(slug) ?: chapters
                } else {
                    chapters
                }
            },
        )
    }

    private fun parseMangaDetails(document: org.jsoup.nodes.Document, slug: String): SManga? {
        val titleElement = document.selectFirst("h1") ?: return null
        val detailsContainer = titleElement.parent()
        val statusText = detailsContainer?.select("span")
            ?.firstOrNull { element ->
                element.text().lowercase() in detailStatuses
            }
            ?.text()
            ?.lowercase()
        return SManga(
            url = slug,
            title = titleElement.text(),
            thumbnailUrl = detailsContainer?.parent()?.selectFirst("img")?.absUrl("src"),
            author = titleElement.nextElementSibling()?.select("span")?.last()?.text(),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("h2:containsOwn(Nội dung) + p")?.text())
                .build(),
            status = when (statusText) {
                "đang tiến hành" -> SManga.Status.ONGOING
                "hoàn thành" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            stats = SManga.Stats(views = statByIcon(document, "eye")?.parseCount()),
            extraInfo = listOfNotNull(
                statByIcon(document, "book-open")?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Số chương", it) },
                statByIcon(document, "calendar")?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Cập nhật", it) },
            ),
        )
    }

    private fun statByIcon(document: org.jsoup.nodes.Document, icon: String): String? = document
        .selectFirst("span.inline-flex:has(svg.lucide-$icon) span.font-semibold")
        ?.text()
        ?.takeIf { it.isNotEmpty() }

    private val detailStatuses = setOf("đang tiến hành", "hoàn thành")

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val payload = document.extractNextJs<ReaderPayload> { element ->
            element is JsonObject &&
                "chapter" in element &&
                "encryptedMap" in element &&
                "mapNonce" in element
        }
            ?: return emptyList()
        val mapData = payload.encryptedMap?.let { encryptedMap ->
            payload.mapNonce?.let { mapNonce ->
                decodeMap(
                    encrypted = encryptedMap,
                    nonce = mapNonce,
                    count = payload.rows * payload.cols,
                ).joinToString(",")
            }
        }

        return payload.chapter.pages
            .sortedBy(ReaderPage::pageOrder)
            .mapIndexed { index, page ->
                val imageUrl = if (page.isScrambled && mapData != null) {
                    page.imageUrl.toHttpUrl().newBuilder()
                        .fragment(
                            "mm:${page.scrambleRows ?: payload.rows}:${page.scrambleCols ?: payload.cols}:$mapData",
                        )
                        .build()
                        .toString()
                } else {
                    page.imageUrl
                }
                Page(index, imageUrl = imageUrl)
            }
    }
}
