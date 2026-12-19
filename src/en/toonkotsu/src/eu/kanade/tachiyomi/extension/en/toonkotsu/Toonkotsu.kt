package eu.kanade.tachiyomi.extension.en.toonkotsu

import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.head
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.extractNextJsRsc
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.intOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Toonkotsu :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    private val englishCovers get() = preferences.getBoolean(PREF_ENGLISH_COVERS, true)

    override val supportsFilterFetching = true

    override val supportsRelatedMangas = true

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(SlicedPageInterceptor())
        .rateLimit(1, 1.seconds) { it.pathSegments.take(2) == listOf("api", "chapters") }

    // The site redirects RSC requests without `_rsc` to the same url with it
    private suspend fun fetchRsc(url: HttpUrl) = client.get(url.newBuilder().addQueryParameter("_rsc", null).build(), headersBuilder().set("RSC", "1").build(), Fetch.XHR)

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page) { addQueryParameter("sort", "follows") }

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page) { addQueryParameter("sort", "updated") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = browse(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        val included = mutableListOf<String>()
        val excluded = mutableListOf<String>()
        filters.forEach { filter ->
            when (filter) {
                is UrlFilter -> filter.addTo(this)
                is TagGroup -> filter.state.forEach {
                    if (it.isIncluded()) included += it.id
                    if (it.isExcluded()) excluded += it.id
                }
                else -> {}
            }
        }
        if (included.isNotEmpty()) addQueryParameter("tags", included.joinToString(","))
        if (excluded.isNotEmpty()) addQueryParameter("without", excluded.joinToString(","))
    }

    private suspend fun browse(page: Int, params: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            params()
            applyContentPreferences()
            // The site's pages count from 0
            if (page > 1) addQueryParameter("page", (page - 1).toString())
        }.build()
        // A slow catalogue query comes back empty and is ready later; the site asks again after 8 s
        val result = fetchBrowse(url)
            ?: run {
                delay(8.seconds)
                fetchBrowse(url)
            }
            ?: throw Exception("The site is not answering right now, try again")
        return MangasPage(result.items.map { it.toSManga(baseUrl, englishCovers) }, result.hasNextPage)
    }

    private suspend fun fetchBrowse(url: HttpUrl): BrowseResultDto? {
        val data = fetchRsc(url).extractNextJs<BrowseDto> { it is JsonObject && "filters" in it && "result" in it }
            ?: throw Exception("The site didn't return its catalogue, try again")
        return data.result
    }

    private fun HttpUrl.Builder.applyContentPreferences() {
        val current = build()
        if (!preferences.getBoolean(PREF_ADULT, false) && current.queryParameter("rating") == null) {
            addQueryParameter("rating", "safe,suggestive")
        }
        val blocked = commaList(PREF_BLOCKED_TAGS)
        if (blocked.isNotEmpty()) {
            val without = current.queryParameter("without")?.split(',').orEmpty() + blocked
            setQueryParameter("without", without.distinct().joinToString(","))
        }
    }

    // Author, group and tag pages ignore `page`; the same lists on /browse don't
    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty)
        val (param, value, sort) = when (url.pathSegments.first().takeIf { url.isSiteUrl() && slug != null }) {
            "tag" -> Triple("tags", slug, "follows")
            "tags" -> Triple("btags", slug!!.substringBefore('-'), "follows")
            "author" -> Triple("by", slug, "follows")
            "group" -> Triple("group", slug, "updated")
            else -> return super.getMangasByUrl(url, page)
        }
        return browse(page) {
            addQueryParameter(param, value)
            addQueryParameter("sort", sort)
        }
    }

    private fun HttpUrl.isSiteUrl() = host.removePrefix("www.") == baseUrl.toHttpUrl().host

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (!url.isSiteUrl()) return null
        val id = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val mangaId = when (url.pathSegments.first()) {
            "manga" -> id
            "read" -> id.substringBefore("~")
            "title" -> resolveOldId("/title/$id")
            else -> return null
        }
        return mangaDetails(mangaId).apply { initialized = true }
    }

    // Library entries from before the site's rework store "/title/<old id>", which the site redirects to the new id
    private fun storedId(manga: SManga): String = manga.memo["id"]?.stringOrNull ?: manga.url

    override fun getMangaUrl(manga: SManga): String = storedId(manga).let { if (it.startsWith("/title/")) "$baseUrl$it" else "$baseUrl/manga/$it" }

    private suspend fun mangaId(manga: SManga): String = storedId(manga).let { if (it.startsWith("/title/")) resolveOldId(it) else it }

    private suspend fun resolveOldId(path: String): String = client.head("$baseUrl$path").use { response ->
        val segments = response.request.url.pathSegments
        segments.getOrNull(1)?.takeIf { segments.first() == "manga" } ?: throw Exception("This title is no longer on the site, migrate it")
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = mangaId(manga)
        val memo = if (manga.url != id) buildJsonObject { put("id", id) } else manga.memo
        return SMangaUpdate(
            manga = {
                val details = if (fetchDetails) mangaDetails(id) else manga
                details.apply {
                    url = manga.url
                    this.memo = memo
                }
            },
            chapters = { if (fetchChapters) chapterList(id) else chapters },
        )
    }

    private suspend fun fetchMangaPage(id: String): String = fetchRsc("$baseUrl/manga/$id".toHttpUrl()).body.string()

    private suspend fun mangaDetails(id: String): SManga {
        val rsc = fetchMangaPage(id)
        val card = rsc.mangaPage().manga
        val synopsis = rsc.extractNextJsRsc<DescriptionDto> { it is JsonObject && it.keys == setOf("text") }
        val tags = rsc.extractNextJsRsc<TagListDto> { it is JsonObject && ((it["tags"] as? JsonArray)?.firstOrNull() as? JsonObject)?.containsKey("spoiler") == true }
        val ldJson = rsc.extractNextJsRsc<LdScriptDto> { it is JsonObject && it["type"]?.stringOrNull == "application/ld+json" }
            ?.content?.json?.parseAs<LdJsonDto>()
        val trackers = rsc.extractNextJsRsc<JsonObject> { it is JsonObject && it["data-links"]?.stringOrNull == "trackers" }
        val cover = rsc.extractNextJsRsc<CoverDto> { it is JsonObject && it["mangaId"]?.stringOrNull == id && it["editions"] is JsonObject }
        val showSpoilers = preferences.getBoolean(PREF_SPOILER_TAGS, false)
        return card.toSManga(baseUrl, englishCovers, cover?.editions).apply {
            genres = (card.genres() + tags?.tags.orEmpty().filter { showSpoilers || !it.spoiler }.map { it.name })
                .distinctBy { it.lowercase() }
            description = MarkdownDescription.Builder().markdown(synopsis?.text).build()
            rating = SManga.Rating.of(card.rating, max = 10)
            extraInfo = listOf(SManga.ExtraInfo("Year", card.year?.toString()))
            externalLinks = trackers?.findLinks().orEmpty()
            altTitles = listOfNotNull(card.altTitle, card.native) + ldJson?.alternateName.orEmpty()
        }
    }

    // The site answers its error and not-found pages with 200
    private fun String.mangaPage() = extractNextJsRsc<MangaPageDto> { it is JsonObject && "manga" in it && "collections" in it && "groups" in it }
        ?: throw Exception("The site didn't return this title, try again")

    // Tracker buttons: the site's label on a wrapper whose child is the link element ["$", "a", key, props]
    private fun JsonElement.findLinks(): List<SManga.ExternalLink> = when (this) {
        is JsonObject -> {
            val href = ((this["children"] as? JsonArray)?.getOrNull(3) as? JsonObject)?.get("href")?.stringOrNull
            val label = this["label"]?.stringOrNull
            if (label != null && href != null) listOf(SManga.ExternalLink(label, href)) else values.flatMap { it.findLinks() }
        }
        is JsonArray -> flatMap { it.findLinks() }
        else -> emptyList()
    }

    // One entry per group and chapter, like the site's list
    private suspend fun chapterList(id: String): List<SChapter> {
        val data = client.get("$baseUrl/api/chapters/$id", Fetch.XHR.from("/manga/$id")).parseAs<ChaptersDto>()
        val hiddenGroups = commaList(PREF_HIDDEN_GROUPS)
        val shown = data.chapters.filterNot { chapter -> hiddenGroups.any(chapter::isFromGroup) }
        val list = when (preferences.getString(PREF_CHAPTER_LIST, ONE_PER_GROUP)) {
            ONE_PER_CHAPTER -> {
                val preferredGroups = commaList(PREF_PREFERRED_GROUPS, DEFAULT_PREFERRED_GROUPS)
                // Likes only break ties, the site ignores a failed request too
                val likes = client.get("$baseUrl/api/chapter-likes/$id", Fetch.XHR.from("/manga/$id"), ensureSuccess = false)
                    .use { if (it.isSuccessful) it.parseAs<ChapterLikesDto>().likes else emptyMap() }
                shown.groupBy { it.key(data.numbersReset) }.values.map { same ->
                    same.sortedWith(
                        compareBy<ChapterDto> { chapter -> preferredGroups.indexOfFirst(chapter::isFromGroup).takeIf { it >= 0 } ?: preferredGroups.size }
                            .thenByDescending { likes[it.id] ?: 0 },
                    ).first()
                }
            }
            ALL_UPLOADS -> return shown.reversed().flatMap { listOf(it.toSChapter()) + it.otherUploads() }
            else -> shown
        }
        return list.reversed().map { it.toSChapter() }
    }

    private fun commaList(key: String, default: String = "") = preferences.getString(key, default).orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read/${chapter.url}"

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = fetchMangaPage(mangaId(manga)).mangaPage()
        .groups.flatMap { it.items }.map { it.manga.toSManga(baseUrl, englishCovers) }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.startsWith("/")) throw Exception("Refresh the chapter list")
        val pages = chapter.memo["pages"]?.intOrNull
            ?: fetchRsc("$baseUrl/read/${chapter.url}".toHttpUrl())
                .extractNextJs<ReaderChapterDto> { it is JsonObject && it["id"]?.stringOrNull == chapter.url && "pages" in it }
                ?.pages
            ?: throw Exception("This upload is no longer available")
        return List(pages) { index -> Page(index, imageUrl = "$baseUrl/api/page/${chapter.url}/data/$index") }
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/tags", Fetch.XHR).parseAs<TagsDto>().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val tags = data?.parseAs<TagsDto>()?.tags.orEmpty().groupBy { it.group }
        return FilterList(
            listOfNotNull<Filter<*>>(
                SortFilter(),
                OriginFilter(),
                StatusFilter(),
                DemographicFilter(),
                RatingFilter(),
                tags["genre"]?.let { TagGroup("Genres", it) },
                tags["format"]?.let { TagGroup("Format", it) },
                tags["theme"]?.let { TagGroup("Themes", it) },
                tags["content"]?.let { TagGroup("Content tags", it) },
                TagModeFilter().takeIf { tags.isNotEmpty() },
                NumberFilter("Year from", "from"),
                NumberFilter("Year to", "to"),
                ChapterCountFilter(),
            ),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_ADULT
            title = "Show 18+ content"
            setDefaultValue(false)
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_ENGLISH_COVERS
            title = "Prefer English covers"
            setDefaultValue(true)
        }.let(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_BLOCKED_TAGS
            title = "Blocked tags"
            summary = "Tag names, comma-separated"
            dialogTitle = "Blocked tags"
            setDefaultValue("")
        }.let(screen::addPreference)

        val preferredGroups = EditTextPreference(screen.context).apply {
            key = PREF_PREFERRED_GROUPS
            title = "Preferred groups"
            summary = "Group names, comma-separated. Default: $DEFAULT_PREFERRED_GROUPS"
            dialogTitle = "Preferred groups"
            setDefaultValue(DEFAULT_PREFERRED_GROUPS)
            setEnabled(preferences.getString(PREF_CHAPTER_LIST, ONE_PER_GROUP) == ONE_PER_CHAPTER)
        }

        ListPreference(screen.context).apply {
            key = PREF_CHAPTER_LIST
            title = "Chapter list"
            entries = arrayOf("One per group", "One per chapter", "All uploads")
            entryValues = arrayOf(ONE_PER_GROUP, ONE_PER_CHAPTER, ALL_UPLOADS)
            summary = "%s"
            setDefaultValue(ONE_PER_GROUP)
            setOnPreferenceChangeListener { _, newValue ->
                preferredGroups.setEnabled(newValue == ONE_PER_CHAPTER)
                true
            }
        }.let(screen::addPreference)

        screen.addPreference(preferredGroups)

        EditTextPreference(screen.context).apply {
            key = PREF_HIDDEN_GROUPS
            title = "Blocked groups"
            summary = "Group names, comma-separated"
            dialogTitle = "Blocked groups"
            setDefaultValue("")
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SPOILER_TAGS
            title = "Show spoiler tags"
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    companion object {
        private const val PREF_ADULT = "show_hentai"
        private const val PREF_ENGLISH_COVERS = "pref_english_covers"
        private const val PREF_SPOILER_TAGS = "pref_spoiler_tags"
        private const val PREF_BLOCKED_TAGS = "pref_excluded_tags"
        private const val PREF_CHAPTER_LIST = "pref_chapter_list"
        private const val PREF_PREFERRED_GROUPS = "pref_preferred_groups"
        private const val PREF_HIDDEN_GROUPS = "pref_hidden_groups"
        private const val DEFAULT_PREFERRED_GROUPS = "Official"
        private const val ONE_PER_GROUP = "group"
        private const val ONE_PER_CHAPTER = "chapter"
        private const val ALL_UPLOADS = "all"
    }
}
