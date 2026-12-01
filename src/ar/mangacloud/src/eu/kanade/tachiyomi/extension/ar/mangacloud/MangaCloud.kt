package eu.kanade.tachiyomi.extension.ar.mangacloud

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.firestore.Firestore
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MangaCloud : KeiSource() {

    private val firestore = Firestore(PROJECT_ID, apiKey = API_KEY, client = { client }, headers = { headers })

    // Keyed by orderBy: Popular and Latest page independently
    private val pageTokens = mutableMapOf<String?, String?>()

    override suspend fun getPopularManga(page: Int) = getMangaPage(page, orderBy = null)

    override suspend fun getLatestUpdates(page: Int) = getMangaPage(page, orderBy = "updatedAt desc")

    private suspend fun getMangaPage(page: Int, orderBy: String?): MangasPage {
        val pageToken = if (page == 1) null else pageTokens[orderBy]
        val result = firestore.listDocuments(COLLECTION, PAGE_SIZE, pageToken, orderBy)
        pageTokens[orderBy] = result.nextPageToken
        return MangasPage(result.documents.mapNotNull { it.fieldsAs<MangaDto>().toSManga(it.id) }, result.nextPageToken != null)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val orderBy = filters.firstInstanceOrNull<SortFilter>()?.selected
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected

        val mangas = firestore.listAllDocuments(COLLECTION, SEARCH_PAGE_SIZE, orderBy)
            .mapNotNull { document ->
                val manga = document.fieldsAs<MangaDto>()
                val matches = (query.isBlank() || manga.matches(query.trim())) &&
                    (genre == null || genre in manga.genres) &&
                    (status == null || manga.status == status)
                if (matches) manga.toSManga(document.id) else null
            }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.getOrNull(0) != "manga") return null
        val id = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getManga(id)
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getManga(manga.url) ?: manga else manga },
        chapters = { if (fetchChapters) getChapters(manga.url) else chapters },
    )

    private suspend fun getManga(id: String): SManga? = firestore.getDocument("$COLLECTION/$id").fieldsAs<MangaDto>().toSManga(id)

    private suspend fun getChapters(mangaId: String): List<SChapter> = firestore.listAllDocuments(
        "$COLLECTION/$mangaId/chapters",
        CHAPTER_PAGE_SIZE,
        orderBy = "index desc",
        mask = listOf("chapterNumber", "updatedAt"),
    ).map { it.fieldsAs<ChapterDto>().toSChapter(mangaId, it.id) }

    override suspend fun getPageList(chapter: SChapter): List<Page> = firestore.getDocument("$COLLECTION/${chapter.url}", mask = listOf("pages"))
        .fieldsAs<PagesDto>()
        .toPages()

    override fun getMangaUrl(manga: SManga): String = siteUrl(manga.url)

    override fun getChapterUrl(chapter: SChapter): String = siteUrl(chapter.url.substringBeforeLast('/'))

    private fun siteUrl(path: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("manga")
        .addPathSegments(path)
        .build()
        .toString()

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = firestore.listAllDocuments(COLLECTION, SEARCH_PAGE_SIZE, mask = listOf("genres"))
        .flatMap { it.fieldsAs<GenresDto>().genres }
        .distinct()
        .sorted()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            StatusFilter(),
            data?.parseAs<List<String>>()?.takeIf { it.isNotEmpty() }?.let(::GenreFilter),
        ),
    )

    companion object {
        private const val PROJECT_ID = "ninja-brew-crew-4d79c"
        private const val API_KEY = "AIzaSyAvdmgz_r_d89Eo8JBs9vAjUAJR451bMYU"
        private const val COLLECTION = "cloudmangas"
        private const val PAGE_SIZE = 20
        private const val SEARCH_PAGE_SIZE = 300
        private const val CHAPTER_PAGE_SIZE = 1000
    }
}
