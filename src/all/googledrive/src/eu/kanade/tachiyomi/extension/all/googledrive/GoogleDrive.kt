package eu.kanade.tachiyomi.extension.all.googledrive

import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParseDate
import keiyoushi.zip.range
import keiyoushi.zip.readZipEntry
import keiyoushi.zip.zipDirectory
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.IOException
import java.time.Year
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class GoogleDrive :
    KeiSource(),
    ConfigurableSource {

    override val supportsLatest = false

    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ZipInterceptor())

    // Each linked folder is one page
    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val libraries = libraries()
        if (libraries.isEmpty()) throw Exception("Add Google Drive folder links in the extension settings")
        val mangas = listFolder(libraries[page - 1]).files
            .filter { it.isFolder && it.name.contains(query, ignoreCase = true) }
            .map { SManga(url = it.id, title = it.name) }
        return MangasPage(mangas, page < libraries.size)
    }

    // A folder with images or archives is one manga, any other folder a library of them
    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host) return MangasPage(emptyList(), false)
        val id = url.folderId() ?: return MangasPage(emptyList(), false)
        val folder = listFolder(id)
        val mangas = if (folder.files.any { it.isImage || it.isArchive }) {
            listOf(SManga(url = id, title = folder.title))
        } else {
            folder.files.filter { it.isFolder }.map { SManga(url = it.id, title = it.name) }
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val folder = listFolder(manga.url)
        val chapterList = folder.toChapters(manga.url)
        return SMangaUpdate(
            manga = { if (fetchDetails) getMangaDetails(manga, folder, chapterList.lastOrNull()) else manga },
            // Chapters come from the same listing, so they are returned whatever fetchChapters says
            chapters = { chapterList },
        )
    }

    private suspend fun getMangaDetails(manga: SManga, folder: DriveFolder, firstChapter: SChapter?): SManga {
        manga.title = folder.title
        val zip = firstChapter?.takeIf { it.isZip }?.let { remoteZip(it.url) }
        // Like the app's Local source, details missing from the folder come from its first chapter
        val chapterFiles = when {
            firstChapter == null || firstChapter.isFile -> emptyList()
            firstChapter.url == manga.url -> folder.files
            else -> listFolder(firstChapter.url).files
        }

        val comicInfo = folder.files.firstOrNull { it.isComicInfo }
        val detailsJson = folder.files.firstOrNull { !it.isFolder && it.extension == "json" }
        val chapterComicInfo = chapterFiles.firstOrNull { it.isComicInfo }
        when {
            comicInfo != null -> fetchXml(comicInfo.id).applyComicInfo(manga)
            detailsJson != null -> client.get(downloadUrl(detailsJson.id), Fetch.XHR).parseAs<DetailsJson>().applyTo(manga)
            chapterComicInfo != null -> fetchXml(chapterComicInfo.id).applyComicInfo(manga)
            zip != null -> zip.comicInfo()?.applyComicInfo(manga)
        }

        manga.thumbnailUrl = folder.files.firstOrNull { it.isImage && it.baseName.equals("cover", ignoreCase = true) }
            ?.let { downloadUrl(it.id) }
            ?: zip?.imageUrls()?.firstOrNull()
            ?: chapterFiles.filter { it.isImage }.minWithOrNull(compareBy(NATURAL_ORDER) { it.name })?.let { downloadUrl(it.id) }
        return manga
    }

    private fun DriveFolder.toChapters(mangaId: String): List<SChapter> {
        val chapters = files.filter { it.isFolder || it.isArchive || it.isUnsupported }.map { file ->
            SChapter(
                url = file.id,
                name = file.baseName,
                dateUpload = parseDate(file.modified),
                memo = buildJsonObject {
                    when {
                        file.isArchive -> put(MEMO_TYPE, TYPE_ZIP)
                        file.isUnsupported -> put(MEMO_TYPE, file.extension)
                    }
                },
            )
        }
        val loose = if (files.any { it.isImage }) listOf(SChapter(url = mangaId, name = title)) else emptyList()
        return (chapters + loose).sortedWith(compareByDescending(NATURAL_ORDER) { it.name })
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/drive/folders/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = if (chapter.isFile) "$baseUrl/file/d/${chapter.url}/view" else "$baseUrl/drive/folders/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val urls = when (val type = chapter.memo[MEMO_TYPE]?.stringOrNull) {
            TYPE_ZIP -> remoteZip(chapter.url).imageUrls()

            null -> listFolder(chapter.url).files
                .filter { it.isImage }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .map { downloadUrl(it.id) }

            else -> throw Exception("Only CBZ/ZIP files and folders of images can be read; convert $type files to CBZ")
        }
        return urls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    private suspend fun listFolder(id: String): DriveFolder {
        val response = client.get("$baseUrl/embeddedfolderview?id=$id&hl=en", Fetch.DOCUMENT, ensureSuccess = false)
        if (!response.isSuccessful) {
            response.close()
            throw IOException(
                when (response.code) {
                    401, 404 -> "Folder not found. For a private folder, log in to Google in WebView"
                    else -> "Could not list the folder: HTTP ${response.code}"
                },
            )
        }
        val document = response.asJsoup()
        val files = document.select(".flip-entry").map { entry ->
            // A shortcut's entry id is the shortcut itself, so a folder's own id comes from its link
            val folderId = entry.selectFirst("a[href]")?.absUrl("href")?.toHttpUrlOrNull()?.folderPathId()
            DriveFile(
                id = folderId ?: entry.id().removePrefix("entry-"),
                name = entry.selectFirst(".flip-entry-title")!!.text(),
                isFolder = folderId != null,
                modified = entry.selectFirst(".flip-entry-last-modified")?.text(),
            )
        }
        return DriveFolder(document.title(), files)
    }

    // Mihon resumes a stopped download with a Range of its own unless the request already has one
    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val fragment = request.url.fragment?.takeIf { request.url.host == DOWNLOAD_HOST } ?: return request
        return request.newBuilder().range(fragment.parseAs<ZipImage>().dataRange()).build()
    }

    private suspend fun fetchXml(id: String) = client.get(downloadUrl(id), Fetch.XHR).asJsoup(Parser.xmlParser())

    private suspend fun remoteZip(id: String): RemoteZip = downloadUrl(id).let { RemoteZip(it, client.zipDirectory(it)) }

    // Each image's location in the archive travels in the URL fragment, for ZipInterceptor to range-fetch
    private fun RemoteZip.imageUrls(): List<String> = directory.entries
        .filter { it.name.isImageName() }
        .sortedWith(compareBy(NATURAL_ORDER) { it.name })
        .map { "$url#${ZipImage(it.name, it.localHeaderOffset, it.compressedSize, it.method, it.localHeaderAllowance).toJsonString()}" }

    private suspend fun RemoteZip.comicInfo(): Document? = directory.entries
        .firstOrNull { it.name.isComicInfoName() }
        ?.let { client.readZipEntry(url, it).buffer().use { source -> source.readUtf8() } }
        ?.let { Parser.xmlParser().parseInput(it, "") }

    // confirm=t skips the virus scan warning page Drive serves for large files
    private fun downloadUrl(id: String) = "https://$DOWNLOAD_HOST/download?id=$id&export=download&confirm=t"

    // Only folders have no type in their memo
    private val SChapter.isFile get() = memo[MEMO_TYPE] != null

    private val SChapter.isZip get() = memo[MEMO_TYPE]?.stringOrNull == TYPE_ZIP

    // Drive leaves out the year for dates in the current year
    private fun parseDate(date: String?): Long = DATE_FORMAT.tryParseDate(date).takeIf { it != 0L }
        ?: CURRENT_YEAR_DATE_FORMAT.tryParseDate(date?.let { "${Year.now().value} $it" })

    private fun libraries(): List<String> = preferences.getString(FOLDERS_PREF, "")!!
        .lines()
        .mapNotNull { line -> line.trim().toHttpUrlOrNull()?.folderId() }

    private fun HttpUrl.folderId(): String? = folderPathId() ?: queryParameter("id")

    private fun HttpUrl.folderPathId(): String? {
        val index = pathSegments.indexOf("folders")
        return if (index < 0) null else pathSegments.getOrNull(index + 1)?.takeIf { it.isNotEmpty() }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = FOLDERS_PREF
            title = "Folders"
            summary = "Google Drive folder links, one per line. Each folder is one page of the Popular list; its subfolders are the manga."
            dialogMessage = "One folder link per line. For private folders, log in to Google in WebView first."
        }.also(screen::addPreference)
    }

    companion object {
        private const val FOLDERS_PREF = "folders"
        private const val MEMO_TYPE = "type"
        private const val TYPE_ZIP = "zip"
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("M/d/yy", Locale.ROOT)
        private val CURRENT_YEAR_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy MMM d", Locale.ENGLISH)
        private val NATURAL_ORDER = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()
    }
}
