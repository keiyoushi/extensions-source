package eu.kanade.tachiyomi.extension.ja.mokuro

import androidx.preference.ListPreference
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import keiyoushi.zip.zipDirectory
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.URLDecoder
import java.net.URLEncoder

// Built through HttpUrl because cover paths contain spaces, parentheses, '#' and
// non-ASCII characters, where a hand-rolled encoder gets the encoding wrong.
private fun coverUrl(apiBase: String, cover: String): String = apiBase.toHttpUrl().newBuilder()
    .addPathSegment("cover")
    .addQueryParameter("path", cover)
    .build()
    .toString()

@Source
abstract class Mokuro :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    private val titleLang: String
        get() = preferences.getString(TITLE_LANG_PREF, TITLE_LANG_DEFAULT) ?: TITLE_LANG_DEFAULT

    private val useLatestVolumeCover: Boolean
        get() = preferences.getBoolean(PREF_USE_LATEST_VOLUME_COVER, PREF_USE_LATEST_VOLUME_COVER_DEFAULT)

    private val apiBase get() = "$baseUrl/catalog/api"

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(CbzInterceptor())
    }

    // ===============================
    // Popular
    // ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val catalog = getCatalog()
        val pref = titleLang
        val covers = getCoverIndex()
        return MangasPage(catalog.series.map { it.toSManga(pref, covers.urlFor(it.seriesTitle)) }, false)
    }

    // ===============================
    // Latest
    // ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val catalog = getCatalog()
        val pref = titleLang
        val covers = getCoverIndex()
        val mangas = catalog.series
            .sortedByDescending { it.updatedAt.orEmpty() }
            .map { it.toSManga(pref, covers.urlFor(it.seriesTitle)) }
        return MangasPage(mangas, false)
    }

    // ===============================
    // Search
    // ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val catalog = getCatalog()
        val pref = titleLang
        var sequence = catalog.series.asSequence()

        if (query.isNotBlank()) {
            sequence = sequence.filter { it.matches(query, pref) }
        }

        filters.forEach { filter ->
            when (filter) {
                is TagFilter -> {
                    val selected = filter.values[filter.state]
                    if (selected != "All") {
                        sequence = sequence.filter { it.tag?.contains(selected, ignoreCase = true) == true }
                    }
                }
                is SortFilter -> {
                    filter.state?.let { sort ->
                        sequence = if (sort.ascending) {
                            when (sort.index) {
                                0 -> sequence.sortedBy { it.displayTitle(pref).lowercase() }
                                1 -> sequence.sortedBy { it.updatedAt.orEmpty() }
                                else -> sequence
                            }
                        } else {
                            when (sort.index) {
                                0 -> sequence.sortedByDescending { it.displayTitle(pref).lowercase() }
                                1 -> sequence.sortedByDescending { it.updatedAt.orEmpty() }
                                else -> sequence.toList().asReversed().asSequence()
                            }
                        }
                    }
                }
                else -> {}
            }
        }

        val covers = getCoverIndex()
        return MangasPage(sequence.map { it.toSManga(pref, covers.urlFor(it.seriesTitle)) }.toList(), false)
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        TagFilter(),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val host = url.host
        val seriesTitle: String? = when {
            host == baseUrl.toHttpUrl().host -> {
                url.fragment?.takeIf { it.isNotEmpty() }
                    ?: if (url.pathSegments.firstOrNull() == "mokuro-reader") url.pathSegments.getOrNull(1) else null
            }
            host == "reader.mokuro.app" -> {
                val fragment = url.fragment ?: ""
                val cbzParam = fragment.substringAfter("cbz=", "").substringBefore("&").takeIf { it.isNotEmpty() }
                    ?: url.queryParameter("cbz")
                cbzParam?.let { raw ->
                    val decoded = runCatching { URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
                    val cbzHttpUrl = decoded.toHttpUrlOrNull()
                    if (cbzHttpUrl != null && cbzHttpUrl.pathSegments.firstOrNull() == "mokuro-reader") {
                        cbzHttpUrl.pathSegments.getOrNull(1)
                    } else {
                        null
                    }
                }
            }
            else -> null
        }

        if (seriesTitle.isNullOrEmpty()) return null

        val decodedTitle = runCatching { URLDecoder.decode(seriesTitle, Charsets.UTF_8.name()) }.getOrDefault(seriesTitle)
        val catalog = getCatalog()
        val entry = catalog.series.find {
            it.seriesTitle.equals(seriesTitle, ignoreCase = true) ||
                it.seriesTitle.equals(decodedTitle, ignoreCase = true)
        } ?: return null

        return entry.toSManga(titleLang)
    }

    // ===============================
    // Details & Chapters
    // ===============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val catalog = getCatalog()
                val catalogEntry = catalog.series.find { it.seriesTitle == manga.url }
                    ?: throw Exception("Series not found")
                val cover = resolveCoverUrl(manga.url)

                manga.apply {
                    catalogEntry.fillDetails(this, titleLang, cover)
                }
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                val detail = getSeriesDetail(manga.url)
                detail.volumes.asReversed().map { it.toSChapter(detail.seriesTitle) }
            } else {
                chapters
            }
        },
    )

    override fun getMangaUrl(manga: SManga): String {
        val encoded = URLEncoder.encode(manga.url, Charsets.UTF_8.name()).replace("+", "%20")
        return "$baseUrl/catalog#$encoded"
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (seriesPath, volumeName) = chapter.url.split("|", limit = 2)

        val cbzUrl = "$baseUrl/mokuro-reader".toHttpUrl().newBuilder()
            .addPathSegment(seriesPath)
            .addPathSegment("$volumeName.cbz")
            .build()
            .toString()

        val encodedUrl = URLEncoder.encode(cbzUrl, Charsets.UTF_8.name())

        return "https://reader.mokuro.app/#/upload?cbz=$encodedUrl"
    }

    // ===============================
    // Pages
    // ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (seriesPath, volumeName) = chapter.url.split("|", limit = 2)
        val url = "$baseUrl/mokuro-reader".toHttpUrl().newBuilder()
            .addPathSegment(seriesPath)
            .addPathSegment("$volumeName.mokuro")
            .build()

        val response = client.get(url, headers, Fetch.XHR)
        return response.use { resp ->
            val mokuro = resp.parseAs<MokuroDto>()
            val cbzUrl = resp.request.url.newBuilder()
                .encodedPath(resp.request.url.encodedPath.removeSuffix(".mokuro") + ".cbz")
                .build()

            val byName = client.zipDirectory(cbzUrl.toString()).entries.associateBy { it.name }

            mokuro.pages.mapIndexed { index, page ->
                val entry = byName[page.imgPath] ?: throw Exception("Entry not found in CBZ: ${page.imgPath}")
                val data = ImageRequest(
                    page.imgPath,
                    entry.localHeaderOffset,
                    entry.compressedSize,
                    entry.method,
                ).toJsonString()
                Page(index, imageUrl = "$cbzUrl#$data")
            }
        }
    }

    // ===============================
    // Preferences
    // ===============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = TITLE_LANG_PREF
            title = "Display title language"
            summary = "%s"
            entries = arrayOf("Native", "English", "Romaji", "Folder name")
            entryValues = arrayOf("native", "english", "romaji", "folder")
            setDefaultValue(TITLE_LANG_DEFAULT)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_USE_LATEST_VOLUME_COVER
            title = "Use latest volume cover"
            summary = "Show the newest volume's cover instead of the first volume's."
            setDefaultValue(PREF_USE_LATEST_VOLUME_COVER_DEFAULT)
        }.also(screen::addPreference)
    }

    // ===============================
    // Helpers
    // ===============================

    private suspend fun getCatalog(): CatalogDto {
        val response = client.get("$baseUrl/mokuro-reader/catalog.json", Fetch.XHR)
        return response.parseAs<CatalogDto>()
    }

    private suspend fun getSeriesDetail(seriesTitle: String): SeriesDetailDto {
        val url = "$baseUrl/mokuro-reader".toHttpUrl().newBuilder()
            .addPathSegment(seriesTitle)
            .addPathSegment("series.json")
            .build()

        val response = client.get(url, Fetch.XHR)
        return response.parseAs<SeriesDetailDto>()
    }

    // Keyed case-insensitively: a few folder names differ only by case between
    // the catalog and the cover API (e.g. `Kingdom` vs `kingdom`).
    private class CoverIndex(private val apiBase: String, series: List<LibrarySeriesDto>) {
        private val covers = HashMap<String, String>(series.size)

        init {
            for (entry in series) {
                entry.cover?.let { cover ->
                    covers.getOrPut(entry.name.lowercase()) { cover }
                }
            }
        }

        fun urlFor(seriesTitle: String): String? = covers[seriesTitle.lowercase()]?.let { coverUrl(apiBase, it) }
    }

    private suspend fun getCoverIndex(): CoverIndex = CoverIndex(apiBase, client.get("$apiBase/library", Fetch.XHR).parseAs<LibraryDto>().series)

    private suspend fun resolveCoverUrl(seriesTitle: String): String? {
        if (useLatestVolumeCover) {
            val url = "$apiBase/series".toHttpUrl().newBuilder().addQueryParameter("name", seriesTitle).build()
            val cover = client.get(url, Fetch.XHR).parseAs<LibrarySeriesDetailDto>().volumes.lastOrNull { it.cover != null }?.cover
            if (cover != null) return coverUrl(apiBase, cover)
        }
        return getCoverIndex().urlFor(seriesTitle)
    }

    companion object {
        private const val TITLE_LANG_PREF = "mokuro_title_lang"
        private const val TITLE_LANG_DEFAULT = "native"

        private const val PREF_USE_LATEST_VOLUME_COVER = "pref_use_latest_volume_cover"
        private const val PREF_USE_LATEST_VOLUME_COVER_DEFAULT = false
    }
}
