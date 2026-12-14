package eu.kanade.tachiyomi.extension.all.mangadotnet

import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.get
import keiyoushi.utils.getPreferences
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Source
abstract class MangaDot :
    KeiSource(),
    ConfigurableSource {

    // =============================== Setup ===============================
    private val preferences: SharedPreferences = getPreferences {
        val oldChapterKey = "pref_fetch_volume"
        if (contains(oldChapterKey)) {
            val fetchVolumes = getBoolean(oldChapterKey, false)
            edit()
                .putString(CHAPTER_MODE, if (fetchVolumes) "both" else "chapters")
                .remove(oldChapterKey)
                .apply()
        }

        if (contains(NSFW_MODE)) {
            when (val value = all[NSFW_MODE]) {
                is Boolean -> edit()
                    .putString(NSFW_MODE, if (value) "both" else "none")
                    .apply()
                is String -> when (value) {
                    "0" -> edit().putString(NSFW_MODE, "none").apply()
                    "1" -> edit().putString(NSFW_MODE, "1").apply()
                }
            }
        }

        if (all[BROWSE_TYPE_PREF] is String) {
            val value = all[BROWSE_TYPE_PREF] as String
            if (value.isNotEmpty()) {
                edit().putStringSet(BROWSE_TYPE_PREF, setOf("JP", "KR", "CN", "ONESHOT") - value).apply()
            } else {
                edit().remove(BROWSE_TYPE_PREF).apply()
            }
        }

        val demographics = setOf("Josei", "Seinen", "Shoujo", "Shounen")
        val normalExcluded = getStringSet(EXCLUDE_GENRE_PREF, emptySet()) ?: emptySet()
        val adultExcluded = getStringSet(EXCLUDE_GENRE_ADULT_PREF, emptySet()) ?: emptySet()
        val migratedDemos = (normalExcluded + adultExcluded).intersect(demographics)

        if (migratedDemos.isNotEmpty()) {
            val existingDemos = getStringSet(EXCLUDE_DEMOGRAPHIC_PREF, emptySet()) ?: emptySet()
            edit()
                .putStringSet(EXCLUDE_DEMOGRAPHIC_PREF, existingDemos + migratedDemos)
                .putStringSet(EXCLUDE_GENRE_PREF, normalExcluded - demographics)
                .putStringSet(EXCLUDE_GENRE_ADULT_PREF, adultExcluded - demographics)
                .apply()
        }

        if (all[CONTENT_RATING_PREF] is Set<*>) {
            edit().remove(CONTENT_RATING_PREF).apply()
        }
    }

    private val officialPriorityPatterns = listOf(
        "manga plus", "mangaplus", "viz media", "viz manga", "webtoon",
        "tapas", "mangadex", "k manga", "kmanga", "mangaup", "manga up",
        "seven seas entertainment", "emaqi", "inkr", "kodansha usa", "lezhin",
        "kodansha comics", "kadokawa", "mangaplaza", "comikey", "official",
    ).map { Regex("""\b${Regex.escape(it)}\b""") }

    private val demographicNames = setOf("Josei", "Seinen", "Shoujo", "Shounen")

    private fun HttpUrl.Builder.addAdultParam(): HttpUrl.Builder {
        when (adultModePref()) {
            "none" -> addQueryParameter("adult", "0")
            "1" -> addQueryParameter("adult", "1")
            "both" -> addQueryParameter("adult", "both")
        }
        return this
    }

    private val queryLang: String?
        get() = when (lang) {
            "all" -> null
            "pt-BR" -> "pt-br"
            "es-419" -> "es-la"
            "zh-Hant" -> "zh-hk"
            else -> lang
        }

    private fun getLanguageName(lang: String?): String {
        if (lang == null) return "Unknown"
        val code = when (lang) {
            "pt-br" -> "pt-BR"
            "es-la" -> "es-419"
            "zh-hk" -> "zh-Hant"
            else -> lang
        }
        return Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH)
            .replaceFirstChar { it.uppercase() }
    }

    override val supportsRelatedMangas = true

    // ========================= Popular & Latest ==========================
    private suspend fun getViewAllPage(mode: String, page: Int): MangasPage {
        val url = "$baseUrl/view-all/$mode.data".toHttpUrl().newBuilder().apply {
            addAdultParam()
            if (page > 1) addQueryParameter("page", page.toString())
            excludedGenresPref().forEach { genre ->
                addQueryParameter("genre", "-$genre")
            }
            excludedDemographicsPref().forEach { demo ->
                addQueryParameter("genre", "-$demo")
            }
            addQueryParameter("_routes", "pages/ViewAllPage")
            includedTypes().forEach { origin ->
                addQueryParameter("origin", origin)
            }
            browseStatusPref()?.also { addQueryParameter("status", it) }
        }.build()

        val data = client.get(url, Fetch.XHR).use { it.decodeRscAs<Data<ViewAllData>>().data }

        return MangasPage(
            data.data.mangaList.orEmpty().map { it.toSManga(baseUrl) },
            data.data.hasNextPage(),
        )
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getViewAllPage("most-tracked", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getViewAllPage("latest-updates", page)

    // ============================== Search ===============================
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.startsWith("\u200B\u200B")) {
            val name = query.removePrefix("\u200B\u200B")
            val newFilters = filters.apply { firstInstance<ArtistFilter>().state = name }
            return getSearchMangaList(page, "", FilterList(newFilters))
        }
        if (query.startsWith("\u200B")) {
            val name = query.removePrefix("\u200B")
            val newFilters = filters.apply { firstInstance<AuthorFilter>().state = name }
            return getSearchMangaList(page, "", FilterList(newFilters))
        }

        val browseMode = filters.firstInstanceOrNull<BrowseFilter>()?.selected?.takeIf { it.isNotBlank() }
        if (browseMode != null && query.isBlank()) {
            return if (browseMode == "bookmarks") {
                if (!isLoggedIn()) {
                    throw Exception("Login through WebView to view bookmarks")
                }
                val url = "$baseUrl/bookmark.data".toHttpUrl().newBuilder().apply {
                    if (page > 1) addQueryParameter("page", page.toString())
                    addQueryParameter("_routes", "pages/BookmarksPage")
                }.build()
                client.get(url, Fetch.XHR).use { response -> parseBookmarksResponse(response) }
            } else {
                getViewAllPage(browseMode, page)
            }
        }

        val url = "$baseUrl/api/search".toHttpUrl().newBuilder().apply {
            queryLang?.let { addQueryParameter("lang", it) }
            if (query.isNotBlank()) {
                addQueryParameter("search", query)
            }
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "56")

            filters.firstInstanceOrNull<SortFilter>()?.also { filter ->
                if (filter.sort == "" && query.isBlank()) {
                    addQueryParameter("sortBy", "latest")
                } else if (filter.sort.isNotBlank()) {
                    addQueryParameter("sortBy", filter.sort)
                }
                addQueryParameter("sortOrder", if (filter.ascending) "asc" else "desc")
            }

            filters.firstInstanceOrNull<StatusFilter>()?.selected?.also {
                addQueryParameter("status", it)
            }

            filters.firstInstanceOrNull<VolumesFilter>()?.selected?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("has_volumes", it)
            }

            filters.firstInstanceOrNull<ScanlatorFilter>()?.selected?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("has_scanlator", it)
            }

            filters.firstInstanceOrNull<LibraryFilter>()?.selected?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("library", it)
            }

            filters.firstInstanceOrNull<MinRatingFilter>()?.selected?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("min_rating", it)
            }

            filters.firstInstanceOrNull<ContentRatingFilter>()?.also { filter ->
                val included = filter.included
                val excluded = filter.excluded
                if (included.isNotEmpty() || excluded.isNotEmpty()) {
                    val ratings = buildList {
                        addAll(included)
                        addAll(excluded.map { "-$it" })
                    }
                    addQueryParameter("content_rating", ratings.joinToString(","))
                }
            }

            filters.firstInstanceOrNull<TypeFilter>()?.checked?.also { checked ->
                if (checked.isNotEmpty() && checked.toSet() != allOrigins) {
                    addQueryParameter("origin", checked.joinToString(","))
                }
            }

            val genres = buildList {
                filters.firstInstanceOrNull<DemographicFilter>()?.also { filter ->
                    addAll(filter.included)
                    addAll(filter.excluded.map { "-$it" })
                }
                filters.firstInstanceOrNull<GenreFilter>()?.also { filter ->
                    addAll(filter.included)
                    addAll(filter.excluded.map { "-$it" })
                }
            }
            if (genres.isNotEmpty()) {
                addQueryParameter("genres", genres.joinToString(","))
            }

            val tags = buildList {
                filters.findTagFilters().forEach { filter ->
                    addAll(filter.included)
                    addAll(filter.excluded.map { "-$it" })
                }
            }
            if (tags.isNotEmpty()) {
                addQueryParameter("tags", tags.joinToString(","))
            }

            filters.firstInstanceOrNull<MinYearFilter>()?.state?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("year_min", it.trim())
            }

            filters.firstInstanceOrNull<MaxYearFilter>()?.state?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("year_max", it.trim())
            }

            filters.firstInstanceOrNull<MinChaptersFilter>()?.state?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("min_chapters", it.trim())
            }

            filters.firstInstanceOrNull<AuthorFilter>()?.state?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("author", it.trim())
            }

            filters.firstInstanceOrNull<ArtistFilter>()?.state?.takeIf { it.isNotBlank() }?.also {
                addQueryParameter("artist", it.trim())
            }
        }.build()

        val data = client.get(url, Fetch.XHR).use { it.parseAs<MangaList>() }

        val hideAdultCovers = adultModePref() == "none"
        val mangaList = data.mangaList.orEmpty()
        val hasNextPage = data.hasNextPage() && mangaList.isNotEmpty()

        return MangasPage(
            mangaList.map { it.toSManga(baseUrl, hideAdultCovers) },
            hasNextPage,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSize <= 1) return null

        val mangaUrl = when (url.pathSegments[0]) {
            "manga" -> {
                if (url.pathSegments.size < 2) return null
                url.pathSegments[1]
            }
            "chapter", "volume" -> {
                if (url.pathSegments.size < 2) return null
                val chapterUrl = ChapterUrl(
                    id = url.pathSegments[1],
                    source = if (url.pathSegments[0] == "volume") "user" else (url.queryParameter("source") ?: "user"),
                    isVolume = url.pathSegments[0] == "volume",
                )
                val segment = if (chapterUrl.source == "user") "uploads" else "chapters"
                val apiUrl = "$baseUrl/api/$segment/${chapterUrl.id}/images".toHttpUrl()
                client.get(apiUrl, Fetch.XHR).use { it.parseAs<Images>().manga.id.toString() }
            }
            else -> return null
        }

        val tmpManga = SManga(url = mangaUrl, title = "")
        return getMangaUpdate(tmpManga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    // ============================== Filters ==============================
    override val supportsFilterFetching get() = true

    @Serializable
    private class FilterDataDto(
        val genres: List<String>?,
        val tags: List<String>?,
    )

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val facetsDeferred = async {
            val facetsUrl = "$baseUrl/api/search?facets=1".toHttpUrl()
            client.get(facetsUrl, Fetch.XHR).use { it.parseAs<MangaList>() }
        }
        val tagsDeferred = async {
            val tagsUrl = "$baseUrl/api/manga/tags".toHttpUrl()
            client.get(tagsUrl, Fetch.XHR).use { it.parseAs<TagsResponse>() }
        }

        val facetsResponse = facetsDeferred.await()
        val tagsResponse = tagsDeferred.await()

        val genres = facetsResponse.facets?.genres
            ?.map { it.key }
            ?.filter { it !in demographicNames }
            ?.distinct()
            ?.sortedBy { it.lowercase(Locale.ROOT) }

        val tags = tagsResponse.categories
            .asSequence()
            .flatMap { it.tags }
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedBy { it.lowercase(Locale.ROOT) }
            .toList()

        FilterDataDto(genres, tags).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val dto = data?.parseAs<FilterDataDto>()

        val filters = mutableListOf(
            BrowseFilter(),
            SortFilter(),
            StatusFilter(),
            VolumesFilter(),
            ScanlatorFilter(),
            MinRatingFilter(),
        )

        if (isLoggedIn()) {
            filters.add(LibraryFilter())
        }

        filters.addAll(
            listOf(
                ContentRatingFilter(excludedContentRatingPref()),
                TypeFilter(),
                DemographicFilter(excludedDemographicsPref()),
            ),
        )

        val genreList = dto?.genres?.sortedBy { it.lowercase(Locale.ROOT) }
        val tagList = dto?.tags?.sortedBy { it.lowercase(Locale.ROOT) }

        if (genreList != null) {
            filters.add(GenreFilter(genreList, excludedGenresPref()))
        }

        if (tagList != null) {
            val tagFilters = mutableListOf<TagFilter>()

            val otherTags = tagList.filter { it.first().lowercaseChar() !in 'a'..'z' }
            if (otherTags.isNotEmpty()) {
                tagFilters.add(TagFilter("0-9 / Misc", otherTags))
            }

            val chunks = listOf(
                "A-C" to 'a'..'c',
                "D-H" to 'd'..'h',
                "I-L" to 'i'..'l',
                "M-O" to 'm'..'o',
                "P-S" to 'p'..'s',
                "T-V" to 't'..'v',
                "W-Z" to 'w'..'z',
            )

            chunks.forEach { (name, range) ->
                val chunkTags = tagList.filter { it.first().lowercaseChar() in range }
                if (chunkTags.isNotEmpty()) {
                    tagFilters.add(TagFilter(name, chunkTags))
                }
            }

            if (tagFilters.isNotEmpty()) {
                filters.add(TagsGroupFilter(tagFilters.toList()))
            }
        }

        filters.add(MinYearFilter())
        filters.add(MaxYearFilter())
        filters.add(MinChaptersFilter())
        filters.add(AuthorFilter())
        filters.add(ArtistFilter())

        return FilterList(filters)
    }

    private fun FilterList.findTagFilters(): List<TagFilter> = flatMap { filter ->
        when (filter) {
            is TagFilter -> listOf(filter)
            is Filter.Group<*> -> filter.state.filterIsInstance<TagFilter>()
            else -> emptyList()
        }
    }

    private suspend fun fetchForYouItems(): List<BrowseManga> {
        if (!isLoggedIn()) return emptyList()
        val forYouUrl = "$baseUrl/api/manga/for-you?limit=100".toHttpUrl().newBuilder().apply {
            addAdultParam()
        }.build()
        val cache = CacheControl.Builder().maxAge(6.hours).build()
        return client.get(forYouUrl, Fetch.XHR, cacheControl = cache).use { response ->
            response.parseAs<MangaItemsResponse>().items
        }
    }

    private suspend fun fetchFollowingReads(): List<BrowseManga> {
        if (!isLoggedIn()) return emptyList()
        val url = "$baseUrl/api/discovery/following-reads?limit=30"
        val cache = CacheControl.Builder().maxAge(6.hours).build()
        return client.get(url, Fetch.XHR, cacheControl = cache).use { response ->
            response.parseAs<MangaItemsResponse>().items
        }
    }

    // ============================== Details ==============================
    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val url = "$baseUrl/manga/${manga.url}.data?_routes=pages/MangaDetailPage".toHttpUrl()
                val data = client.get(url, Fetch.XHR).use { it.decodeRscAs<Data<MangaData>>().data }
                data.mangaData.manga.toSManga(baseUrl, showTagsPref(), data.mangaData.volumeCount)
            } else {
                manga
            }
        },
        chapters = { if (fetchChapters) fetchChapterListInternal(manga) else chapters },
    )

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = coroutineScope {
        val url = "$baseUrl/manga/${manga.url}.data?_routes=pages/MangaDetailPage".toHttpUrl()
        val dataDeferred = async { client.get(url, Fetch.XHR).use { it.decodeRscAs<Data<RelatedData>>().data } }
        val followingReadsDeferred = async { fetchFollowingReads() }
        val forYouDeferred = async { fetchForYouItems() }

        val data = dataDeferred.await()
        val followingReadsItems = followingReadsDeferred.await()
        val forYouItems = forYouDeferred.await()

        val hideAdultCovers = adultModePref() == "none"

        buildList {
            data.relationsData?.relations?.values?.forEach(::addAll)
            data.suggestions?.let(::addAll)
            addAll(followingReadsItems)
            addAll(forYouItems)
        }.map {
            it.toSManga(baseUrl, hideAdultCovers)
        }
    }

    // ============================= Chapters ==============================
    private suspend fun fetchChapterListInternal(manga: SManga): List<SChapter> = coroutineScope {
        val mode = chapterModePref()
        val deduplicate = preferences.getBoolean(DEDUPLICATE_CHAPTERS, false)

        val chapters = async {
            if (mode != "volumes") {
                fetchChaptersList(manga)
            } else {
                emptyList()
            }
        }
        val volumes = async {
            if (mode != "chapters") {
                val volumesUrl = "$baseUrl/api/manga/${manga.url}/volumes".toHttpUrl().newBuilder().apply {
                    queryLang?.let { addQueryParameter("lang", it) }
                }.build()
                client.get(volumesUrl, Fetch.XHR).use { response ->
                    val volumesList = response.parseAs<List<Volume>>()
                    val filteredVolumes = if (lang == "all") {
                        volumesList
                    } else {
                        volumesList.filter { it.language == null || it.language.equals(lang, true) || it.language.equals(queryLang, true) }
                    }
                    filteredVolumes.map { volume ->
                        SChapter(
                            url = ChapterUrl(volume.id.toString(), volume.source, true).toJsonString(),
                            name = "Volume ${(volume.volume ?: 0f).toString().removeSuffix(".0")}",
                        ).apply {
                            chapterNumber = 0f
                            scanlators = listOfNotNull(
                                listOfNotNull(
                                    if (lang == "all") volume.language?.let { getLanguageName(it) } else null,
                                    volume.groups.map { it.name }.ifEmpty {
                                        listOfNotNull((volume.group ?: volume.scanlator)?.takeIf { it.isNotBlank() })
                                    }.joinToString().takeIf { it.isNotBlank() },
                                ).joinToString(" - ").ifEmpty { null },
                            )
                            dateUpload = Instant.tryParse(volume.date?.replace(" ", "T"))
                            thumbnail = volume.coverUrl?.let { cover ->
                                val coverUrl = if (cover.startsWith("/")) {
                                    baseUrl + cover
                                } else if (cover.startsWith("http")) {
                                    cover
                                } else {
                                    null
                                }
                                coverUrl?.let { SChapter.Thumbnail(it, 3.0 / 4) }
                            }
                        }
                    }
                }
            } else {
                emptyList()
            }
        }

        val chaptersResult = chapters.await()
        val volumesResult = volumes.await()

        val allChapters = if (mode == "volumes" && volumesResult.isEmpty()) {
            fetchChaptersList(manga)
        } else {
            chaptersResult + volumesResult
        }

        val finalChapters = if (deduplicate && allChapters.isNotEmpty()) {
            val prefPatterns = preferences.getString(PREFERRED_SCANLATORS, "")
                ?.split(",")
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotBlank() }
                ?.map { Regex("""\b${Regex.escape(it)}\b""") }
                ?: emptyList()

            val prefPatternsLower = prefPatterns.map { it.pattern.lowercase() }.toSet()
            val fullPriorityPatterns = prefPatterns + officialPriorityPatterns.filter { pattern ->
                pattern.pattern.lowercase() !in prefPatternsLower
            }

            val dedupedChapters = mutableListOf<SChapter>()
            val grouped = allChapters.groupBy { it.chapterNumber }

            for ((chapterNum, chapterGroup) in grouped) {
                if (chapterNum <= 0f || chapterGroup.size == 1) {
                    dedupedChapters.addAll(chapterGroup)
                    continue
                }

                var selectedChapter: SChapter? = null

                for (pattern in fullPriorityPatterns) {
                    val match = chapterGroup.find { ch ->
                        ch.scanlators.any { s -> pattern.containsMatchIn(s.lowercase()) }
                    }
                    if (match != null) {
                        selectedChapter = match
                        break
                    }
                }

                if (selectedChapter == null) {
                    selectedChapter = chapterGroup.first()
                }

                dedupedChapters.add(selectedChapter)
            }
            dedupedChapters
        } else {
            allChapters
        }

        val hasScanlator = finalChapters.any { it.scanlators.isNotEmpty() }
        if (hasScanlator) {
            finalChapters.forEach { it.scanlators = it.scanlators.ifEmpty { listOf("\u200B") } }
        }

        finalChapters
    }

    private suspend fun fetchChaptersList(manga: SManga): List<SChapter> {
        val chaptersUrl = "$baseUrl/api/manga/${manga.url}/chapters/list".toHttpUrl().newBuilder().apply {
            queryLang?.let { addQueryParameter("lang", it) }
        }.build()
        return client.get(chaptersUrl, Fetch.XHR).use { response ->
            val chaptersList = response.parseAs<List<Chapter>>()
            val filteredChapters = if (lang == "all") {
                chaptersList
            } else {
                chaptersList.filter { it.language == null || it.language.equals(lang, true) || it.language.equals(queryLang, true) }
            }
            filteredChapters.map { chapter ->
                SChapter(
                    url = ChapterUrl(chapter.id.toString(), chapter.source, false).toJsonString(),
                    name = buildString {
                        val number = chapter.number?.toString()?.removeSuffix(".0") ?: "0"
                        val name = chapter.name ?: ""
                        if (!name.contains(number)) append("Chapter ", number, ": ")
                        append(name.trim())
                    },
                ).apply {
                    chapterNumber = chapter.number ?: 0f
                    scanlators = listOfNotNull(
                        listOfNotNull(
                            if (lang == "all") chapter.language?.let { getLanguageName(it) } else null,
                            chapter.groups.map { it.name }.ifEmpty {
                                listOfNotNull((chapter.group ?: chapter.scanlator)?.takeIf { it.isNotBlank() })
                            }.joinToString().takeIf { it.isNotBlank() },
                        ).joinToString(" - ").ifEmpty { null },
                    )
                    dateUpload = Instant.tryParse(chapter.date?.replace(" ", "T"))
                }
            }.asReversed()
        }
    }

    // =============================== Pages ===============================
    override fun getChapterUrl(chapter: SChapter): String {
        val chapterUrl = chapter.url.parseAs<ChapterUrl>()
        if (chapterUrl.isVolume) {
            return "$baseUrl/volume/${chapterUrl.id}"
        }
        return baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("chapter")
            addPathSegment(chapterUrl.id)
            if (chapterUrl.source == "user") {
                addQueryParameter("source", "user")
            }
        }.build().toString()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = chapter.url.parseAs<ChapterUrl>()
        val segment = if (chapterUrl.source == "user") "uploads" else "chapters"
        val apiUrl = "$baseUrl/api/$segment/${chapterUrl.id}/images".toHttpUrl()

        val data = client.get(apiUrl, Fetch.XHR).use { it.parseAs<Images>() }

        countViews(data.manga.id)

        val chapterPageUrl = getChapterUrl(chapter)
        return data.images.mapIndexed { index, image ->
            Page(
                index = index,
                url = chapterPageUrl,
                imageUrl = if (image.url.startsWith("/")) {
                    baseUrl + image.url
                } else if (image.url.startsWith("http")) {
                    image.url
                } else {
                    null
                },
            )
        }.filter { it.imageUrl != null }
    }

    private fun countViews(mangaId: Int) {
        val url = "$baseUrl/api/manga/$mangaId/view"
        val request = Request.Builder()
            .url(url)
            .headers(headersBuilder().build())
            .post(FormBody.Builder().build())
            .fetch(Fetch.XHR)
            .build()
        client.newCall(request).enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                response.close()
            }

            override fun onFailure(call: Call, e: IOException) {}
        })
    }

    override fun getImageRequest(page: Page): Request {
        val referer = page.url.substringBeforeLast("#")
        return Request.Builder()
            .url(page.imageUrl!!)
            .fetch(Fetch.IMAGE.from(referer))
            .cacheControl(DEFAULT_CACHE_CONTROL)
            .build()
    }

    // ============================ Preferences ============================
    private fun adultModePref(): String = preferences.getString(NSFW_MODE, "none")!!

    private fun chapterModePref() = preferences.getString(CHAPTER_MODE, "chapters")!!

    private fun excludedDemographicsPref(): Set<String> = preferences.getStringSet(EXCLUDE_DEMOGRAPHIC_PREF, emptySet())!!

    private fun excludedContentRatingPref(): Set<String> {
        val highest = preferences.getString(CONTENT_RATING_PREF, "suggestive")!!
        val index = contentRatings.indexOfFirst { it.second == highest }.coerceAtLeast(0)
        return contentRatings.drop(index + 1).map { it.second }.toSet()
    }

    private fun excludedGenresPref(): Set<String> {
        val mode = adultModePref()
        return if (mode == "1" || mode == "both") {
            preferences.getStringSet(EXCLUDE_GENRE_ADULT_PREF, emptySet())!!
        } else {
            preferences.getStringSet(EXCLUDE_GENRE_PREF, emptySet())!!
        }
    }

    private val allOrigins = setOf("JP", "KR", "CN", "EN", "ONESHOT")

    private fun excludedTypesPref(): Set<String> = preferences.getStringSet(BROWSE_TYPE_PREF, emptySet())!!

    private fun includedTypes(): Set<String> {
        val included = allOrigins - excludedTypesPref()
        return if (included.isEmpty() || included == allOrigins) emptySet() else included
    }

    private fun browseStatusPref(): String? = preferences.getString(BROWSE_STATUS_PREF, "")
        ?.takeIf { it != "" }

    private fun showTagsPref() = preferences.getBoolean(SHOW_TAGS_PREF, true)

    // ============================= Bookmarks =============================
    private fun parseBookmarksResponse(response: Response): MangasPage = try {
        val decoded = response.decodeRsc()
            ?: throw Exception("Login through WebView to view bookmarks")
        val routeContent = decoded["pages/BookmarksPage"]
            ?: throw Exception("Login through WebView to view bookmarks")

        val container = findRscObjectContaining(routeContent, "entries")
        val hideAdultCovers = adultModePref() == "none"

        val data = container?.parseAs<BookmarksData>() ?: BookmarksData(emptyList(), null, null, null)
        val entries = data.entries

        if (entries.isEmpty() && !isLoggedIn()) {
            throw Exception("Login through WebView to view bookmarks")
        }

        MangasPage(
            entries.map { it.toSManga(baseUrl, hideAdultCovers) },
            data.hasNextPage(),
        )
    } catch (e: Exception) {
        if (e.message == "Login through WebView to view bookmarks") throw e
        throw Exception("Login through WebView to view bookmarks")
    }

    private fun findRscObjectContaining(element: JsonElement, fieldName: String): JsonObject? {
        when (element) {
            is JsonObject -> {
                if (fieldName in element) return element
                for (value in element.values) {
                    findRscObjectContaining(value, fieldName)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findRscObjectContaining(item, fieldName)?.let { return it }
                }
            }
            else -> {}
        }
        return null
    }

    private fun isLoggedIn(): Boolean {
        val cookies = android.webkit.CookieManager.getInstance().getCookie(baseUrl) ?: return false
        return cookies.contains("__Secure-mangadot_session")
    }

    // ============================= Settings ==============================
    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val mode = adultModePref()

        val nsfwPref = ListPreference(screen.context).apply {
            key = NSFW_MODE
            title = "NSFW (18+) Content"
            entries = arrayOf("No 18+", "18+ Only", "Both 18+ & No 18+")
            entryValues = arrayOf("none", "1", "both")
            setDefaultValue("none")
            summary = "%s"
        }
        screen.addPreference(nsfwPref)

        val contentRatingPref = ListPreference(screen.context).apply {
            key = CONTENT_RATING_PREF
            title = "Content Rating"
            entries = contentRatings.map { "Up to ${it.first}" }.toTypedArray()
            entryValues = contentRatings.map { it.second }.toTypedArray()
            setDefaultValue("suggestive")
            summary = "%s"
        }
        screen.addPreference(contentRatingPref)

        val browseTypePref = MultiSelectListPreference(screen.context).apply {
            key = BROWSE_TYPE_PREF
            title = "Type Blacklist"
            entries = arrayOf("Manga", "Manhwa", "Manhua", "OEL", "One Shot")
            entryValues = arrayOf("JP", "KR", "CN", "EN", "ONESHOT")
            setDefaultValue(emptySet<String>())
            summary = "Exclude types from Popular & Latest."
        }
        screen.addPreference(browseTypePref)

        val browseStatusPref = ListPreference(screen.context).apply {
            key = BROWSE_STATUS_PREF
            title = "Status Filter"
            entries = arrayOf("Any Status", "Ongoing", "Completed", "Hiatus")
            entryValues = arrayOf("", "Ongoing", "Completed", "Hiatus")
            setDefaultValue("")
            summary = "Applies to Popular & Latest."
        }
        screen.addPreference(browseStatusPref)

        val showTagsPref = SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_TAGS_PREF
            title = "Show Tags In Details"
            summary = "Show tags after genres in manga details."
            setDefaultValue(true)
        }
        screen.addPreference(showTagsPref)

        val chapterModePref = ListPreference(screen.context).apply {
            key = CHAPTER_MODE
            title = "Chapter List Mode"
            entries = arrayOf("Chapters Only", "Volumes Only", "Chapters + Volumes")
            entryValues = arrayOf("chapters", "volumes", "both")
            setDefaultValue("chapters")
            summary = "%s\nNote: Most titles don't have volumes. 'Volumes only' falls back to chapters if none are found."
        }
        screen.addPreference(chapterModePref)

        val dedupeSwitch = SwitchPreferenceCompat(screen.context).apply {
            key = DEDUPLICATE_CHAPTERS
            title = "Deduplicate Chapters"
            summary = "Keep only one version of each chapter, preferring selected scanlators."
            setDefaultValue(false)
        }
        screen.addPreference(dedupeSwitch)

        val priorityPref = EditTextPreference(screen.context).apply {
            key = PREFERRED_SCANLATORS
            title = "Scanlator Priority"
            summary = "Comma-separated, in order of preference. First match wins. Supports unofficial only if scanlator name matches website.\nDefaults to official sources: Manga Plus, VIZ Media, WebToon, Tapas, MangaDex, K Manga, Lezhin, Manga UP, Seven Seas Entertainment, Emaqi, INKR, Kodansha, Kadokawa, MangaPlaza, Comikey"
            setDefaultValue("VIZ Media, MANGA Plus, MangaPlus, Official, WebToon, Tapas, Lezhin, MangaDex, K Manga, Manga UP, Seven Seas Entertainment, Emaqi, INKR, Kodansha USA, Kodansha Comics, Kadokawa, MangaPlaza, Comikey")
            setEnabled(preferences.getBoolean(DEDUPLICATE_CHAPTERS, false))
        }
        screen.addPreference(priorityPref)

        dedupeSwitch.setOnPreferenceChangeListener { _, newValue ->
            priorityPref.setEnabled(newValue as Boolean)
            true
        }

        val sortedDemographics = demographicNames.sortedBy { it.lowercase(Locale.ROOT) }.toTypedArray()
        val demographicPref = MultiSelectListPreference(screen.context).apply {
            key = EXCLUDE_DEMOGRAPHIC_PREF
            title = "Demographic Blacklist"
            summary = "Exclude demographics when browsing."
            entries = sortedDemographics
            entryValues = sortedDemographics
            setDefaultValue(emptySet<String>())
        }
        screen.addPreference(demographicPref)

        val filters = getFilterList()
        val genresFromFilters = filters.firstInstanceOrNull<GenreFilter>()?.state?.map { it.name }

        val excludedNormal = preferences.getStringSet(EXCLUDE_GENRE_PREF, emptySet()) ?: emptySet()
        val excludedAdult = preferences.getStringSet(EXCLUDE_GENRE_ADULT_PREF, emptySet()) ?: emptySet()

        val genres = (genresFromFilters ?: (excludedNormal + excludedAdult).filter { it !in demographicNames })
            .distinct()
            .sortedBy { it.lowercase(Locale.ROOT) }

        val normalGenrePref = MultiSelectListPreference(screen.context).apply {
            key = EXCLUDE_GENRE_PREF
            title = "Genre Blacklist"
            summary = "Exclude genres when browsing without 18+ content."
            entries = genres.toTypedArray()
            entryValues = genres.toTypedArray()
            setDefaultValue(emptySet<String>())
            setEnabled(genres.isNotEmpty() && mode == "none")
        }
        screen.addPreference(normalGenrePref)

        val adultGenrePref = MultiSelectListPreference(screen.context).apply {
            key = EXCLUDE_GENRE_ADULT_PREF
            title = "Genre Blacklist (Adult Mode)"
            summary = "Exclude genres when browsing with 18+ content."
            entries = genres.toTypedArray()
            entryValues = genres.toTypedArray()
            setDefaultValue(emptySet<String>())
            setEnabled(genres.isNotEmpty() && (mode == "1" || mode == "both"))
        }
        screen.addPreference(adultGenrePref)

        nsfwPref.setOnPreferenceChangeListener { _, newValue ->
            val newMode = newValue as String
            normalGenrePref.setEnabled(genres.isNotEmpty() && newMode == "none")
            adultGenrePref.setEnabled(genres.isNotEmpty() && (newMode == "1" || newMode == "both"))
            true
        }
    }

    // ============================ RSC Decoder ============================
    private inline fun <reified T> Response.decodeRscAs(): T {
        val decoded = decodeRsc()
            ?: throw IllegalStateException("Failed to decode RSC response")
        val routes = request.url.queryParameter("_routes")
        return if (routes != null) {
            val routeElement = decoded[routes]
                ?: throw IllegalStateException("Route '$routes' not found in RSC response")
            routeElement.parseAs<T>()
        } else {
            decoded.parseAs<T>()
        }
    }

    private fun Response.decodeRsc(): JsonElement? {
        val lines = body.string().lines()
        val flat = lines.first().parseAs<JsonArray>().toMutableList()

        // Values the server sent after the first line, by placeholder slot
        val promises = mutableMapOf<Int, Int>()
        for (line in lines.drop(1).filter { line -> line.isNotEmpty() }) {
            val (head, payload) = line.split(':', limit = 2)
            val value = payload.parseAs<JsonElement>()
            val valueIndex = if (value is JsonArray) {
                val start = flat.size
                flat.addAll(value)
                start
            } else {
                value.int
            }
            if (head[0] == 'P') promises[head.drop(1).toInt()] = valueIndex
        }

        val cache = arrayOfNulls<Any>(flat.size)
        val nil = Any()
        fun resolve(i: Int): JsonElement? {
            if (i < 0) return null
            cache[i]?.let { return if (it === nil) null else it as JsonElement }
            val result = when (val el = flat[i]) {
                is JsonNull -> null
                is JsonPrimitive -> if (el.isString) JsonPrimitive(el.content) else el
                // Placeholder for a late value, or a pointer to a value sent earlier
                is JsonArray -> when (el.firstOrNull()) {
                    JsonPrimitive("P") -> promises[el[1].int]?.let(::resolve)
                    JsonPrimitive("Z") -> resolve(el[1].int)
                    else -> JsonArray(
                        el.map {
                            resolve(it.int) ?: JsonNull
                        },
                    )
                }
                is JsonObject -> JsonObject(
                    el.entries.associate { (k, v) ->
                        (flat[k.removePrefix("_").toInt()] as JsonPrimitive).content to
                            (resolve(v.int) ?: JsonNull)
                    },
                )
            }
            cache[i] = result ?: nil
            return result
        }
        return resolve(0)
    }
}

private const val NSFW_MODE = "pref_nsfw_mode"
private const val CHAPTER_MODE = "pref_chapter_mode"
private const val EXCLUDE_GENRE_PREF = "pref_exclude_genre"
private const val EXCLUDE_GENRE_ADULT_PREF = "pref_exclude_genre_adult"
private const val BROWSE_TYPE_PREF = "pref_browse_type"
private const val BROWSE_STATUS_PREF = "pref_browse_status"
private const val DEDUPLICATE_CHAPTERS = "pref_deduplicate_chapters"
private const val PREFERRED_SCANLATORS = "pref_preferred_scanlators"
private const val EXCLUDE_DEMOGRAPHIC_PREF = "pref_exclude_demographic"
private const val CONTENT_RATING_PREF = "pref_content_rating"
private const val SHOW_TAGS_PREF = "pref_show_tags"
