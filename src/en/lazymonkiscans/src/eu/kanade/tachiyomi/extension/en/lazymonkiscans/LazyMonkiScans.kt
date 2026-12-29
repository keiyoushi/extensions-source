package eu.kanade.tachiyomi.extension.en.lazymonkiscans

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.firestore.Firestore
import keiyoushi.firestore.parseAsFirestoreDocument
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import kotlin.io.encoding.Base64

@Source
abstract class LazyMonkiScans : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::storedImageInterceptor)

    private val firestore = Firestore("lazymonkiscan", apiKey = API_KEY, client = { client }, headers = { headers })

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(
        fetchMangas().entries.sortedByDescending { it.value.views }.map { (id, manga) -> manga.toSManga(id, coverUrl(id, manga.coverUrl)) },
        false,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = coroutineScope {
        val chapters = async { fetchChapters(listOf("mangaId", "createdAt")) }
        val mangas = fetchMangas()
        val lastUpdate = chapters.await().values.groupBy({ it.mangaId }, { it.createdAtMillis }).mapValues { (_, dates) -> dates.max() }
        MangasPage(
            mangas.entries.sortedByDescending { (id, manga) -> lastUpdate[id] ?: manga.createdAtMillis }.map { (id, manga) -> manga.toSManga(id, coverUrl(id, manga.coverUrl)) },
            false,
        )
    }

    // The site loads every series at once and filters them itself
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected
        val mangas = fetchMangas().entries
            .filter { (_, manga) -> manga.title.contains(query.trim(), ignoreCase = true) }
            .filter { (_, manga) -> genre == null || genre in manga.genres }
            .sortedByDescending { it.value.views }
        return MangasPage(mangas.map { (id, manga) -> manga.toSManga(id, coverUrl(id, manga.coverUrl)) }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.queryParameter("manga") ?: return null
        val manga = SManga.create().apply { this.url = "/?view=manga&manga=$id" }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = getMangaUrl(manga).toHttpUrl().queryParameter("manga")!!

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    val details = firestore.getDocument("$DATA_PATH/mangas/$id").fieldsAs<MangaDto>()
                    details.toSMangaDetails(id, coverUrl(id, details.coverUrl))
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters) {
                    // The site reads the whole chapters collection and keeps the series' own
                    fetchChapters(CHAPTER_FIELDS, mangaId = id)
                        .entries.sortedByDescending { it.value.listOrder }
                        .map { (chapterId, chapter) -> chapter.toSChapter(chapterId) }
                } else {
                    chapters
                }
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = getChapterUrl(chapter).toHttpUrl().queryParameter("chapter")!!
        val document = firestore.getDocument("$DATA_PATH/chapters/$id", listOf("pages", "source", "externalId")).fieldsAs<ChapterPagesDto>()
        val imageUrls = if (document.source == "mangadex") {
            // Chapters taken from MangaDex keep only its id: the site asks MangaDex@Home for the pages
            client.get("$MANGADEX_API/at-home/server/${document.externalId}", mangaDexHeaders, Fetch.XHR).parseAs<AtHomeDto>().imageUrls
        } else {
            document.imageUrls.map { page ->
                if (page.startsWith(STORED_IMAGE_PREFIX)) {
                    firestore.documentUrl("$DATA_PATH/images/${page.removePrefix(STORED_IMAGE_PREFIX)}", listOf("data")).toString()
                } else {
                    page
                }
            }
        }
        return imageUrls.mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = fetchMangas(listOf("title", "genres")).values
        .flatMap { it.genres }
        .distinct()
        .sorted()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<String>>().orEmpty())

    // MangaDex's API challenges browser agents, so it gets the agent its own extension sends
    private val mangaDexHeaders: Headers
        get() = headersBuilder().set("User-Agent", "Tachiyomi " + System.getProperty("http.agent")).build()

    private suspend fun fetchMangas(fields: List<String> = MANGA_LIST_FIELDS): Map<String, MangaDto> = firestore.listAllDocuments("$DATA_PATH/mangas", pageSize = 300, mask = fields)
        .associate { it.id to it.fieldsAs<MangaDto>() }

    // Every series' chapters, or those of [mangaId]; a document is matched before it is decoded
    private suspend fun fetchChapters(fields: List<String>, mangaId: String? = null): Map<String, ChapterDto> = firestore.listAllDocuments("$DATA_PATH/chapters", pageSize = 300, mask = fields)
        .filter { document ->
            val documentMangaId = document.fields.getStringOrNull("mangaId")
            documentMangaId != null && (mangaId == null || documentMangaId == mangaId)
        }
        .associate { it.id to it.fieldsAs<ChapterDto>() }

    // Covers are links or images stored in the document itself
    private fun coverUrl(id: String, cover: String?): String? = when {
        cover.isNullOrEmpty() -> null
        cover.startsWith("data:") -> firestore.documentUrl("$DATA_PATH/mangas/$id", listOf("coverUrl")).toString()
        else -> cover
    }

    // Images stored in Firestore come as a data: URI inside a document
    private fun storedImageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val field = request.url.queryParameter("mask.fieldPaths")?.takeIf { it in STORED_IMAGE_FIELDS }
        if (request.url.host != FIRESTORE_HOST || field == null) return chain.proceed(request)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response
        val dataUri = response.parseAsFirestoreDocument().fields.getStringOrNull(field)
            ?: throw IOException("No image data")
        val mediaType = dataUri.substringAfter("data:").substringBefore(";").toMediaType()
        val bytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(dataUri.substringAfter("base64,"))
        return response.newBuilder()
            .header("Content-Type", mediaType.toString())
            .removeHeader("Content-Length")
            .body(bytes.toResponseBody(mediaType))
            .build()
    }

    companion object {
        private const val FIRESTORE_HOST = "firestore.googleapis.com"
        private const val DATA_PATH = "artifacts/lazymonki-public/public/data"

        private const val API_KEY = "AIzaSyCf2juYah43MfbuEtGndbh08zzC2tN4m8E"

        private const val MANGADEX_API = "https://api.mangadex.org"

        private const val STORED_IMAGE_PREFIX = "firestore:img:"

        private val STORED_IMAGE_FIELDS = setOf("data", "coverUrl")

        private val MANGA_LIST_FIELDS = listOf("title", "coverUrl", "genres", "views", "createdAt")

        private val CHAPTER_FIELDS = listOf("mangaId", "number", "chapterNumber", "title", "type", "createdAt")
    }
}
