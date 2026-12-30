package eu.kanade.tachiyomi.extension.all.xcomic

import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import keiyoushi.utils.string
import keiyoushi.utils.toMangaLanguage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import java.util.Locale

@Source
abstract class XCOMIC :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(defaultIndex = 0)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(defaultIndex = 1)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val idMatch = idQueryRegex.matchEntire(query.trim())
        if (idMatch != null) {
            val id = idMatch.groupValues[1]
            val manga = resolveIdLookup(id) ?: throw Exception("Entry id '$id' not found")
            return MangasPage(listOf(manga), false)
        }

        var sort: String? = null
        var contentRating = emptyList<String>()
        var types = emptyList<String>()
        var demographics = emptyList<String>()
        val incGenres = mutableListOf<String>()
        val excGenres = mutableListOf<String>()
        var incGenresMode: String? = null
        var excGenresMode: String? = null
        var releaseYearMin: Int? = null
        var releaseYearMax: Int? = null
        var incOLangs = emptyList<String>()
        var incTLangs = if (lang == "all") emptyList() else listOf(mapLangCode(lang))
        var origStatus = emptyList<String>()
        var chapMin = ""
        var chapMax = ""

        filters.forEach { filter ->
            when (filter) {
                is ContentRatingFilter -> contentRating = filter.selected
                is TypeFilter -> types = filter.selected
                is DemographicFilter -> demographics = filter.selected
                is TriStateGroupFilter -> {
                    incGenres.addAll(filter.included)
                    excGenres.addAll(filter.excluded)
                }
                is GenreInModeFilter -> incGenresMode = filter.selected
                is GenreExModeFilter -> excGenresMode = filter.selected
                is YearFilter -> {
                    filter.state.takeIf { it.isNotEmpty() }?.let { year ->
                        if (year.contains("-")) {
                            releaseYearMin = year.substringBefore("-").trim().toIntOrNull()
                            releaseYearMax = year.substringAfter("-").trim().toIntOrNull()
                        } else {
                            val y = year.trim().toIntOrNull()
                            releaseYearMin = y
                            releaseYearMax = y
                        }
                    }
                }
                is OriginalLanguageFilter -> incOLangs = filter.selected
                is TranslationLanguageFilter -> {
                    if (filter.selected.isNotEmpty() && lang == "all") {
                        incTLangs = filter.selected
                    }
                }
                is OriginalStatusFilter -> origStatus = filter.selected
                is SortFilter -> sort = filter.selected
                is MinChapterFilter -> chapMin = filter.state.trim()
                is MaxChapterFilter -> chapMax = filter.state.trim()
                else -> {}
            }
        }

        val chapMinNum = chapMin.toIntOrNull()
        val chapMaxNum = chapMax.toIntOrNull()

        val chapCount = when {
            chapMinNum != null && chapMaxNum != null -> "${chapMinNum.coerceAtLeast(1)}-${chapMaxNum.coerceAtLeast(1)}"
            chapMinNum != null -> "${chapMinNum.coerceAtLeast(1)}"
            chapMaxNum != null -> "1-${chapMaxNum.coerceAtLeast(1)}"
            else -> null
        }

        val variables = ApiTitleBrowseVariables(
            page = page,
            size = BROWSE_PAGE_SIZE,
            init = (page - 1) * BROWSE_PAGE_SIZE,
            sortby = sort,
            word = query,
            where = "browse",
            releaseYearMin = releaseYearMin,
            releaseYearMax = releaseYearMax,
            incTypes = types,
            incDemographics = demographics,
            incContentRatings = contentRating,
            incGenres = incGenres,
            excGenres = excGenres,
            incGenresMode = incGenresMode,
            excGenresMode = excGenresMode,
            incOLangs = incOLangs,
            incTLangs = incTLangs,
            origStatus = origStatus,
            chapCount = chapCount,
            ignoreGlobalGenres = isIgnoreGenreBlocklist(),
        )

        val wrapper = ApiTitleBrowseWrapper(variables)
        return coroutineScope {
            val itemsDeferred = async {
                val payload = graphQLBody(query = TITLE_BROWSE_QUERY, variables = wrapper)
                client.post("$baseUrl/query/", Fetch.XHR, payload).parseGraphQLAs<TitleBrowseData>()
            }
            val pagerDeferred = async {
                val payload = graphQLBody(query = TITLE_BROWSE_PAGER_QUERY, variables = wrapper)
                client.post("$baseUrl/query/", Fetch.XHR, payload).parseGraphQLAs<TitleBrowsePagerData>().pager
            }

            val mangas = itemsDeferred.await().items.orEmpty()
                .map { it.toSManga(baseUrl, ::cleanTitleIfNeeded) }
                .distinctBy { it.url }
            MangasPage(mangas, pagerDeferred.await().hasNextPage())
        }
    }

    // Details list the fetched chapters' uploaders, and the chapter cache state goes into the manga memo only once
    // the chapters arrived (apps save the manga before the chapters)
    @Suppress("KeiEagerMangaUpdateRequest")
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = coroutineScope {
        val (title, editions) = resolveStoredTitle(manga.url) ?: error("Title not found: ${manga.url}")
        val comicNode = if (fetchDetails) async { fetchDetailsNode(title, editions) } else null
        val deduplicate = isDeduplicateChapters()
        val editionFilter = includedEditionLabels().sorted().joinToString(",")
        val editionFingerprint = editions.fingerprint()
        val chaptersCurrent = isChapterCacheCurrent(manga, editions, editionFingerprint, editionFilter, deduplicate)

        val chapterList = when {
            !fetchChapters -> chapters
            chaptersCurrent -> postProcessChapters(disambiguateEditionLabels(chapters))
            editions.sources.isEmpty() -> emptyList()
            else -> fetchAllChapters(editions.sources, deduplicate)
        }

        val uploaders = chapterList.mapNotNull { it.uploader() }.distinct()
        val details = comicNode?.await()?.toSManga(manga.url, baseUrl, ::cleanTitleIfNeeded, title, editions.lastPublicAt, uploaders) ?: manga
        details.applyLanguages(title, editions)

        val chapterMemo = if (fetchChapters && !chaptersCurrent && editions.sources.isNotEmpty()) {
            buildChapterMemo(manga.memo, editionFingerprint, editionFilter, deduplicate)
        } else {
            manga.memo
        }
        details.memo = buildTitleMemo(chapterMemo, title)

        SMangaUpdate(details, chapterList)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.host !in SITE_HOSTS || segments.size < 2 || segments[0] !in listOf("title", "source", "comic")) return null
        val id = segments[1].substringBefore("-")
        // Source and comic pages name an edition
        val titleId = if (segments[0] == "title") id else fetchComicNode(id)?.titleId ?: return null
        return resolveIdLookup(titleId)
    }

    override fun getMangaUrl(manga: SManga): String {
        val titleId = manga.memo[MANGA_TITLE_ID_MEMO]?.string ?: manga.url.substringBefore(':')
        return "$baseUrl/title/$titleId"
    }

    private suspend fun resolveIdLookup(id: String): SManga? {
        val (title, editions) = resolveStoredTitle(id) ?: return null
        val manga = title.toBrowseNode().toSManga(baseUrl, ::cleanTitleIfNeeded)
        val details = fetchDetailsNode(title, editions)?.toSManga(manga.url, baseUrl, ::cleanTitleIfNeeded, title, editions.lastPublicAt, emptyList()) ?: manga
        return details.apply {
            memo = buildTitleMemo(memo, title)
            initialized = true
            applyLanguages(title, editions)
        }
    }

    private fun SManga.applyLanguages(title: TitleNodeData, editions: TitleEditions) {
        originalLanguage = title.originalLanguage?.let(::languageTag)
        if (lang == "all") {
            language = editions.sources.mapNotNull { edition -> edition.translatedLanguage?.let(::languageTag) }.toMangaLanguage()
        }
    }

    // The site's language codes ("pt_br", "zh_hk", "_t" for other) as BCP 47 tags
    private fun languageTag(code: String): String? = when (code) {
        "", "_t" -> null
        "zh_hk" -> "zh-Hant"
        else -> Locale.forLanguageTag(code.replace('_', '-')).toLanguageTag()
    }

    // The edition with the most chapters carries the summary and tags
    private suspend fun fetchDetailsNode(title: TitleNodeData, editions: TitleEditions): ComicNode? {
        val comicId = editions.bestComicId ?: title.comicIds.orEmpty().firstOrNull() ?: return null
        return fetchComicNode(comicId)
    }

    private suspend fun fetchComicNode(id: String): ComicNode? {
        val payload = graphQLBody(query = COMIC_NODE_QUERY, variables = ApiIdVariables(id))
        return client.post("$baseUrl/query/", Fetch.XHR, payload).parseGraphQLAs<ComicNodeData>().response.data
    }

    private suspend fun fetchState(url: String): QwikState = client.get(url, Fetch.DOCUMENT).asJsoup()
        .selectFirst("script[type=qwik/state]")!!.data()
        .parseAs<JsonArray>()
        .let(::QwikState)

    // The title page carries the title and every public edition with chapters, of all languages
    private suspend fun fetchTitle(id: String): Pair<TitleNodeData, TitleEditions>? {
        val state = fetchState("$baseUrl/title/$id")
        val title = state.findObjects { it.idOrNull() == id && "comic_ids" in it }.firstOrNull()?.parseAs<TitleNodeData>()
            ?: return null
        title.mergedTo?.takeIf { title.isMerged == true && it != id }?.let { return fetchTitle(it) }

        val comicIds = title.comicIds.orEmpty().toSet()
        val expectedLanguage = if (lang == "all") null else mapLangCode(lang)
        val editions = state.findObjects { it.idOrNull() in comicIds && "chaps_normal" in it }
            .map { it.parseAs<EditionData>() }
            .distinctBy { it.id }
            .filter { it.isLive() && (expectedLanguage == null || it.translatedLanguage == expectedLanguage) }
            .map { edition ->
                ChapterEdition(
                    comicId = edition.id,
                    label = edition.subName.normalizeEditionLabel(),
                    lastPublicAt = edition.chapterUpTo?.data?.datePublic,
                    chapterCount = edition.chapsNormal,
                    translatedLanguage = edition.translatedLanguage,
                )
            }
            .sortedBy { it.comicId }
        return title to TitleEditions(editions)
    }

    private suspend fun resolveStoredTitle(storedUrl: String): Pair<TitleNodeData, TitleEditions>? {
        val ids = storedUrl.split(':', limit = 2).distinct()

        fetchTitle(ids.first())?.let { return it }

        for (comicId in ids) {
            val parentId = fetchComicNode(comicId)?.titleId ?: continue
            return fetchTitle(parentId)
        }
        return null
    }

    private fun JsonObject.idOrNull(): String? = (this["id"] as? JsonPrimitive)?.contentOrNull

    // The fingerprint holds each edition's chapter count and newest chapter date
    private fun isChapterCacheCurrent(
        manga: SManga,
        editions: TitleEditions,
        editionFingerprint: String,
        editionFilter: String,
        deduplicate: Boolean,
    ): Boolean = editions.hasUsableFreshness &&
        manga.memo[MEMO_EDITION_FINGERPRINT]?.string == editionFingerprint &&
        manga.memo[MEMO_CHAPTER_DATA_VERSION]?.string?.toIntOrNull() == CHAPTER_DATA_VERSION &&
        manga.memo[MEMO_DEDUPLICATE]?.string == deduplicate.toString() &&
        manga.memo[MEMO_SOURCES_FILTER]?.string.orEmpty() == editionFilter

    private fun buildChapterMemo(
        original: JsonObject,
        editionFingerprint: String,
        editionFilter: String,
        deduplicate: Boolean,
    ) = buildJsonObject {
        original.forEach { (key, value) -> put(key, value) }
        put(MEMO_EDITION_FINGERPRINT, editionFingerprint)
        put(MEMO_CHAPTER_DATA_VERSION, CHAPTER_DATA_VERSION.toString())
        put(MEMO_DEDUPLICATE, deduplicate.toString())
        put(MEMO_SOURCES_FILTER, editionFilter)
    }

    private fun buildTitleMemo(original: JsonObject, title: TitleNodeData) = buildJsonObject {
        original.forEach { (key, value) -> put(key, value) }
        put(MANGA_TITLE_ID_MEMO, title.id)
    }

    private class ChapterEdition(
        val comicId: String,
        val label: String?,
        val lastPublicAt: Long?,
        val chapterCount: Int?,
        val translatedLanguage: String?,
    )

    private class TitleEditions(val sources: List<ChapterEdition>) {
        val bestComicId: String?
            get() = sources.maxByOrNull { it.chapterCount ?: Int.MIN_VALUE }?.comicId

        val lastPublicAt: Long?
            get() = sources.mapNotNull { it.lastPublicAt }.maxOrNull()

        val hasUsableFreshness: Boolean
            get() = sources.isNotEmpty() && sources.all { edition ->
                (edition.lastPublicAt ?: 0L) > 0L || edition.chapterCount == 0
            }

        fun fingerprint(): String = buildJsonArray {
            sources.sortedBy { it.comicId }.forEach { edition ->
                add(
                    buildJsonObject {
                        put("comicId", edition.comicId)
                        put("label", edition.label.orEmpty())
                        put("lastPublicAt", edition.lastPublicAt ?: 0L)
                        put("chapterCount", edition.chapterCount?.let { JsonPrimitive(it) } ?: JsonNull)
                        put("translatedLanguage", edition.translatedLanguage.orEmpty())
                    },
                )
            }
        }.toString()
    }

    private suspend fun fetchAllChapters(sources: List<ChapterEdition>, deduplicate: Boolean): List<SChapter> = coroutineScope {
        val chapters = sources.map { source ->
            async { fetchChapterList(source.comicId, deduplicate, source.label) }
        }.awaitAll().flatten()
        postProcessChapters(disambiguateEditionLabels(chapters))
    }

    private fun disambiguateEditionLabels(chapters: List<SChapter>): List<SChapter> {
        val chapterLabels = chapters.mapNotNull { chapter ->
            val label = chapter.scanlators.firstOrNull().normalizeEditionLabel() ?: chapter.uploader().normalizeEditionLabel()
            val comicId = chapter.comicId()
            if (label == null || comicId == null) null else Triple(chapter, label, comicId)
        }
        val collidingEditions = chapterLabels
            .groupBy { (_, label, _) -> label.lowercase() }
            .mapValues { (_, entries) -> entries.map { it.third }.distinct().takeIf { it.size > 1 }.orEmpty() }
            .filterValues { it.isNotEmpty() }

        return chapters.onEach { chapter ->
            val label = chapter.scanlators.firstOrNull().normalizeEditionLabel() ?: chapter.uploader().normalizeEditionLabel()
            val comicId = chapter.comicId()
            chapter.scanlators = listOfNotNull(
                when {
                    label == null -> null
                    comicId != null && comicId in collidingEditions[label.lowercase()].orEmpty() -> "$label [$comicId]"
                    else -> label
                },
            )
        }
    }

    private suspend fun fetchChapterList(comicId: String, deduplicate: Boolean, editionLabel: String?): List<SChapter> = coroutineScope {
        val pageSize = if (deduplicate) 1000 else 100

        val firstPage = fetchChapterListPage(comicId, 1, deduplicate, pageSize, editionLabel)
        val allChapters = firstPage.chapters.toMutableList()
        val totalItems = firstPage.total

        if (firstPage.hasNextPage) {
            if (totalItems == null || totalItems <= pageSize) {
                error("Chapter pagination is incomplete for comic $comicId")
            }
            val totalPages = (totalItems + (pageSize - 1)) / pageSize

            val pages = (2..totalPages).map { pageNum ->
                async { pageNum to fetchChapterListPage(comicId, pageNum, deduplicate, pageSize, editionLabel) }
            }.awaitAll()

            pages.forEach { (pageNum, page) ->
                if (page.hasNextPage != (pageNum < totalPages) || page.total != totalItems) {
                    error("Chapter pagination changed while fetching comic $comicId")
                }
                allChapters.addAll(page.chapters)
            }
        } else if (totalItems != null && totalItems > pageSize) {
            error("Chapter pagination ended early for comic $comicId")
        }

        if (totalItems != null && allChapters.size != totalItems) {
            error("Expected $totalItems chapters for comic $comicId, received ${allChapters.size}")
        }

        allChapters
    }

    // Chapters merged from several editions are only ordered by their numbers
    @Suppress("KeiChapterSort")
    private fun postProcessChapters(chapters: List<SChapter>): List<SChapter> {
        val includedEditions = includedEditionLabels()
        val filtered = if (includedEditions.isEmpty()) {
            chapters
        } else {
            chapters.filter { chapter ->
                val label = chapter.scanlators.firstOrNull().normalizeEditionLabel()?.lowercase() ?: return@filter false
                label in includedEditions || includedEditions.any { base -> label.startsWith("$base [") }
            }
        }

        return if (isGroupByEdition()) {
            filtered.sortedWith(compareBy<SChapter> { it.scanlators.firstOrNull()?.lowercase().orEmpty() }.thenByDescending { it.number?.takeIf(Double::isFinite) ?: Double.NEGATIVE_INFINITY })
        } else {
            filtered.sortedByDescending { it.number?.takeIf(Double::isFinite) ?: Double.NEGATIVE_INFINITY }
        }
    }

    private suspend fun fetchChapterListPage(
        comicId: String,
        page: Int,
        deduplicate: Boolean,
        pageSize: Int,
        editionLabel: String?,
    ): ChapterListPage {
        val select = ApiChapterListSelect(
            comicId = comicId,
            page = page,
            size = pageSize,
        )

        val query = if (deduplicate) CHAPTER_UNIQ_LIST_QUERY else CHAPTER_LIST_QUERY
        val payload = graphQLBody(query = query, variables = ApiChapterListWrapper(select))
        val response = client.post("$baseUrl/query/", Fetch.XHR, payload)

        val data = if (deduplicate) {
            response.parseGraphQLAs<ChapterListUniqData>().response
        } else {
            response.parseGraphQLAs<ChapterListData>().response
        }

        return ChapterListPage(
            chapters = data.items.map { it.data.toSChapter(comicId, editionLabel) },
            total = data.paging.total,
            hasNextPage = data.paging.hasNextPage(),
        )
    }

    private class ChapterListPage(
        val chapters: List<SChapter>,
        val total: Int?,
        val hasNextPage: Boolean,
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val payload = graphQLBody(query = CHAPTER_PAGES_QUERY, variables = ApiIdVariables(chapter.url))
        val data = client.post("$baseUrl/query/", Fetch.XHR, payload).parseGraphQLAs<ChapterPagesData>().response.data

        return data.imageUrls.mapIndexed { index, url ->
            Page(index, imageUrl = url.toAbsoluteUrl(baseUrl))
        }
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val urlPath = chapter.memo[CHAPTER_URL_PATH_MEMO]?.string
        return if (urlPath != null) "$baseUrl$urlPath" else "$baseUrl/chapter/${chapter.url}"
    }

    override val supportsFilterFetching: Boolean get() = true

    // The lightest page carrying the site settings, which hold the filter options
    override suspend fun fetchFilterData(): JsonElement = fetchState("$baseUrl/signin")
        .findObjects { "_categorys" in it }
        .first()
        .getValue("_categorys")

    override fun getFilterList(data: JsonElement?): FilterList {
        val categories = data?.parseAs<Map<String, Category>>().orEmpty().entries.sortedBy { it.value.sort }
        fun options(type: String) = categories.filter { it.value.type == type }.map { it.value.text to it.key }

        val contentRatings = options("content_rating")
        val types = options("type")
        val demographics = options("demographic")
        // Genres are the categories without a type
        val genres = options("")
        val formats = options("format")

        return FilterList(
            buildList {
                add(SortFilter())
                if (contentRatings.isNotEmpty()) add(ContentRatingFilter(contentRatings))
                if (types.isNotEmpty()) add(TypeFilter(types))
                add(Filter.Separator())
                if (demographics.isNotEmpty()) add(DemographicFilter(demographics))
                if (genres.isNotEmpty()) add(GenreGroupFilter(genres))
                if (formats.isNotEmpty()) add(FormatFilter(formats))
                add(GenreInModeFilter())
                add(GenreExModeFilter())
                add(Filter.Separator())
                add(OriginalStatusFilter())
                add(OriginalLanguageFilter())
                if (lang == "all") add(TranslationLanguageFilter())
                add(MinChapterFilter())
                add(MaxChapterFilter())
                add(YearFilter())
            },
        )
    }

    private fun cleanTitleIfNeeded(title: String): String {
        var tempTitle = title
        customRemoveTitle().takeIf { it.isNotEmpty() }?.let { customRegex ->
            runCatching {
                tempTitle = tempTitle.replace(Regex(customRegex), "")
            }
        }
        if (isRemoveTitleVersion()) {
            tempTitle = tempTitle.replace(titleRegex, "")
        }
        return tempTitle.trim()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = REMOVE_TITLE_VERSION_PREF
            title = "Remove Version Information From Entry Titles"
            summary = "This removes version tags like '(Official)' or '(Yaoi)' from entry titles.\n" +
                "To update existing entries, enable 'Update library manga titles' in advanced settings and refresh manually."
            setDefaultValue(false)
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = REMOVE_TITLE_CUSTOM_PREF
            title = "Custom Regex To Be Removed From Title"
            summary = customRemoveTitle()
            setDefaultValue("")

            val validate = { str: String ->
                runCatching { Regex(str) }
                    .map { true to "" }
                    .getOrElse { false to it.message }
            }

            setOnBindEditTextListener { editText ->
                editText.addTextChangedListener(
                    object : TextWatcher {
                        override fun beforeTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {}
                        override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {}
                        override fun afterTextChanged(editable: Editable?) {
                            editable ?: return
                            val text = editable.toString()
                            val valid = validate(text)
                            editText.error = if (!valid.first) valid.second else null
                            editText.rootView.findViewById<Button>(android.R.id.button1)?.isEnabled = editText.error == null
                        }
                    },
                )
            }

            setOnPreferenceChangeListener { _, newValue ->
                val isValid = validate(newValue as String).first
                if (isValid) summary = newValue
                isValid
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = IGNORE_GENRE_BLOCKLIST_PREF
            title = "Ignore WebView Genre Blocklist"
            setDefaultValue(false)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = DEDUPLICATE_CHAPTERS_PREF
            title = "Deduplicate Chapter List"
            summary = "Use a deduplicated chapter list from server side.\nNote: May hide duplicate uploads from the same edition."
            setDefaultValue(true)
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = SOURCE_INCLUDE_PREF
            title = "Chapter Editions To Include"
            summary = includeEditionsSummary()
            setDefaultValue("")
            setOnPreferenceChangeListener { _, newValue ->
                summary = includeEditionsSummary(newValue as String)
                true
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = GROUP_BY_SOURCE_PREF
            title = "Group Chapters By Edition"
            summary = "Sort chapters by edition label, then chapter number."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private fun isRemoveTitleVersion(): Boolean = preferences.getBoolean(REMOVE_TITLE_VERSION_PREF, false)
    private fun customRemoveTitle(): String = preferences.getString(REMOVE_TITLE_CUSTOM_PREF, "")!!
    private fun isIgnoreGenreBlocklist(): Boolean = preferences.getBoolean(IGNORE_GENRE_BLOCKLIST_PREF, false)
    private fun isDeduplicateChapters(): Boolean = preferences.getBoolean(DEDUPLICATE_CHAPTERS_PREF, true)
    private fun isGroupByEdition(): Boolean = preferences.getBoolean(GROUP_BY_SOURCE_PREF, false)
    private fun includedEditionLabels(): Set<String> = preferences.getString(SOURCE_INCLUDE_PREF, "")!!
        .split(',')
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

    private fun includeEditionsSummary(value: String = preferences.getString(SOURCE_INCLUDE_PREF, "")!!): String = "Comma-separated edition labels; a base label includes matching editions, while a suffixed label selects one. Current: ${value.ifBlank { "(all editions)" }}"

    private fun mapLangCode(code: String): String = when (code) {
        "pt-BR" -> "pt_br"
        "es-419" -> "es_419"
        "zh-Hant" -> "zh_hk"
        "other" -> "_t"
        else -> code
    }

    companion object {
        private const val REMOVE_TITLE_VERSION_PREF = "REMOVE_TITLE_VERSION"
        private const val REMOVE_TITLE_CUSTOM_PREF = "REMOVE_TITLE_CUSTOM"
        private const val IGNORE_GENRE_BLOCKLIST_PREF = "IGNORE_GENRE_BLOCKLIST"
        private const val DEDUPLICATE_CHAPTERS_PREF = "DEDUPLICATE_CHAPTERS"
        private const val SOURCE_INCLUDE_PREF = "SOURCE_INCLUDE"
        private const val GROUP_BY_SOURCE_PREF = "GROUP_BY_SOURCE"

        private val idQueryRegex = Regex("""^id\s*:?\s*([a-zA-Z0-9_-]+(?::[a-zA-Z0-9_-]+)?)\s*$""", RegexOption.IGNORE_CASE)

        private const val BROWSE_PAGE_SIZE = 48

        // The mirrors, and retired domains whose links still name valid ids
        private val SITE_HOSTS = setOf("xcomic.me", "comik.to", "xcomic.net", "yona.to")

        private const val MEMO_EDITION_FINGERPRINT = "chapterEditions"
        private const val MEMO_CHAPTER_DATA_VERSION = "chapterDataVersion"
        private const val MEMO_DEDUPLICATE = "chapterDeduplicate"
        private const val MEMO_SOURCES_FILTER = "sourcesFilter"
        private const val CHAPTER_DATA_VERSION = 2

        private val titleRegex = Regex(
            """\([^()]*\)|\{[^{}]*\}|\[(?:(?!]).)*]|«[^»]*»|〘[^〙]*〙|「[^」]*」|『[^』]*』|≪[^≫]*≫|﹛[^﹜]*﹜|〖[^〖〗]*〗|\x{1690D}.+?\x{1690D}|《[^》]*》|⌜.+?⌝|⟨[^⟩]*⟩|/Official|/ Official""",
            RegexOption.IGNORE_CASE,
        )
    }
}
