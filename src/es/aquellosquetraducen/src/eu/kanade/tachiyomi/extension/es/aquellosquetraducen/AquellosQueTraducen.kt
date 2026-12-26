package eu.kanade.tachiyomi.extension.es.aquellosquetraducen

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.firestore.Firestore
import keiyoushi.firestore.ListenTarget
import keiyoushi.firestore.structuredQuery
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer
import java.util.Locale

@Source
abstract class AquellosQueTraducen : KeiSource() {

    override val supportsLatest = false

    override val supportsFilterFetching = true

    // Read through the web SDK's Listen channel, like the site; its REST API answers 429
    private val firestore = Firestore(
        "aquellosquetraducen-40706",
        apiKey = FIREBASE_API_KEY,
        appId = FIREBASE_APP_ID,
        client = { client },
        headers = { headers },
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(fetchWorks().map { (id, work) -> work.toSManga(id) }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val types = filters.firstInstance<TypeFilter>().selected
        val selectedGenres = filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty()
        val statuses = filters.firstInstance<StatusFilter>().selected
        val search = query.trim().foldAccents()
        val works = fetchWorks().filter { (_, work) ->
            work.titulo.foldAccents().contains(search) &&
                (types.isEmpty() || work.tipo in types) &&
                (selectedGenres.isEmpty() || work.genres.any { genre -> selectedGenres.any { it.equals(genre, ignoreCase = true) } }) &&
                (statuses.isEmpty() || work.estado in statuses)
        }
        return MangasPage(works.map { (id, work) -> work.toSManga(id) }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = when (url.pathSegments.singleOrNull()) {
            "obra.html" -> url.queryParameter("id")
            "lector.html" -> url.queryParameter("obra")
            else -> null
        }?.takeIf { it.isNotBlank() } ?: return null
        return fetchWork(id).takeUnless { it.isNovel }?.toSManga(id)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = getMangaUrl(manga).toHttpUrl().queryParameter("id")!!
        val work = fetchWork(id)
        return SMangaUpdate(
            work.toSManga(id),
            if (fetchChapters) fetchChapterList(id, work) else chapters,
        )
    }

    private suspend fun fetchChapterList(id: String, work: WorkDto): List<SChapter> {
        val folderId = work.driveFolderId ?: return emptyList()
        return listFiles("'$folderId' in parents and mimeType = '$FOLDER_MIME_TYPE' and trashed = false", "files(id,name,createdTime)")
            .sortedWith(compareByDescending(nameOrder) { it.name })
            .map { it.toSChapter(id) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val folderId = getChapterUrl(chapter).toHttpUrl().queryParameter("cap")!!
        return listFiles("'$folderId' in parents and mimeType contains 'image/' and trashed = false", "files(id,name)")
            .sortedWith(compareBy(nameOrder) { it.name })
            .mapIndexed { index, file -> Page(index, imageUrl = driveImageUrl(file.id)) }
    }

    override suspend fun fetchFilterData(): JsonElement = fetchWorks()
        .flatMap { (_, work) -> work.genres }
        .distinctBy { it.lowercase() }
        .sortedWith(nameOrder)
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            TypeFilter(),
            data?.parseAs<List<String>>()?.takeIf { it.isNotEmpty() }?.let(::GenreFilter),
            StatusFilter(),
        ),
    )

    // The catalogue is a single Firestore collection, ordered like the site's popular list: most liked first
    private suspend fun fetchWorks(): List<Pair<String, WorkDto>> = firestore
        .listen(listOf(ListenTarget.query("", structuredQuery("obras") { orderBy("__name__") })))
        .map { it.id to it.fieldsAs<WorkDto>() }
        .filterNot { (_, work) -> work.isNovel }
        .sortedWith(compareByDescending<Pair<String, WorkDto>> { it.second.likeCount }.thenBy(nameOrder) { it.second.titulo })

    private suspend fun fetchWork(id: String): WorkDto = firestore.listen(listOf(ListenTarget.document("obras/$id")))
        .firstOrNull()?.fieldsAs() ?: throw Exception("Obra no encontrada")

    // Chapters are Drive folders and pages the image files in them, listed with the site's Drive API key
    private suspend fun listFiles(query: String, fields: String): List<FileDto> {
        val url = DRIVE_API_URL.toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fields", fields)
            .addQueryParameter("pageSize", "1000")
            .addQueryParameter("key", DRIVE_API_KEY)
            .build()
        return client.get(url, Fetch.XHR).parseAs<FilesDto>().files
    }

    private fun String.foldAccents() = Normalizer.normalize(this, Normalizer.Form.NFD).replace(diacriticsRegex, "").lowercase()

    companion object {
        private const val FIREBASE_API_KEY = "AIzaSyCOL_GtBxev3zWFf2wKHppkCeO60EElMnM"
        private const val FIREBASE_APP_ID = "1:167034531858:web:08bcd485f60edd5ce1a8cb"
        private const val DRIVE_API_URL = "https://www.googleapis.com/drive/v3/files"
        private const val DRIVE_API_KEY = "AIzaSyAJQ2iPO6fJKzBqsfQ81N9pm9Brr4L_rOU"
        private const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        private val diacriticsRegex = Regex("""\p{Mn}+""")

        // The site sorts names like the browser's localeCompare with { numeric: true, sensitivity: "base" }
        private val nameOrder: Collator = (Collator.getInstance(Locale.ROOT) as RuleBasedCollator).apply {
            strength = Collator.PRIMARY
            numericCollation = true
        }.freeze()
    }
}
