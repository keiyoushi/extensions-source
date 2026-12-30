package eu.kanade.tachiyomi.extension.en.toonkotsu

import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.intOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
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

    // Pages and covers, as the site's reader loads them
    private val imageUrl get() = "https://img.${baseUrl.toHttpUrl().host}"

    private val englishCovers get() = preferences.getBoolean(PREF_ENGLISH_COVERS, true)

    override val supportsFilterFetching = true

    override val supportsRelatedMangas = true

    // Pages without the site's `tkv` cookie answer a script that sets it and reloads
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addCookie("tkv" to "1")
        .addInterceptor(SlicedPageInterceptor())
        .rateLimit(1, 1.seconds) { it.pathSegments.take(2) == listOf("api", "chapters") }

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
        val url = "$baseUrl/api/browse".toHttpUrl().newBuilder().apply {
            params()
            applyContentPreferences()
            // The site's pages count from 0
            if (page > 1) addQueryParameter("page", (page - 1).toString())
        }.build()
        val result = client.get(url, Fetch.XHR.from("/browse")).parseAs<MangaListDto>()
        return MangasPage(result.items.map { it.toSManga(imageUrl, englishCovers) }, result.hasNextPage)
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
            // Chapter ids start with the series id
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

    private val redirectClient by lazy { client.newBuilder().followRedirects(false).build() }

    private suspend fun resolveOldId(path: String): String = redirectClient.head("$baseUrl$path", ensureSuccess = false).use { response ->
        if (!response.isSuccessful && !response.isRedirect) throw HttpException(response.code)
        val segments = response.header("Location")?.let(response.request.url::resolve)?.pathSegments.orEmpty()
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

    private suspend fun mangaDetails(id: String): SManga {
        val titlesUrl = "$baseUrl/api/titles".toHttpUrl().newBuilder().addQueryParameter("ids", id).build()
        val card = client.get(titlesUrl, Fetch.XHR.from("/manga/$id")).parseAs<MangaListDto>().items.firstOrNull()
            ?: throw Exception("This title is no longer on the site, migrate it")
        // Synopsis, tags, tracker links and alt titles are only on the series page
        val page = client.get("$baseUrl/manga/$id", Fetch.DOCUMENT).asJsoup()
        if (page.select("script").none { "self.__next_f" in it.data() }) throw Exception("The site didn't return this title, try again")
        val synopsis = page.extractNextJs<DescriptionDto> { it is JsonObject && it.keys == setOf("text") }
        val tags = page.extractNextJs<TagListDto> { it is JsonObject && ((it["tags"] as? JsonArray)?.firstOrNull() as? JsonObject)?.containsKey("spoiler") == true }
        val links = page.extractNextJs<JsonObject> { it is JsonObject && it["data-links"]?.stringOrNull == "trackers" }
        val ldJson = page.selectFirst("script[type=application/ld+json]")?.data()?.parseAs<LdJsonDto>()
        val showSpoilers = preferences.getBoolean(PREF_SPOILER_TAGS, false)
        return card.toSManga(imageUrl, englishCovers).apply {
            genres = (card.genres() + tags?.tags.orEmpty().filter { showSpoilers || !it.spoiler }.map { it.name })
                .distinctBy { it.lowercase() }
            description = MarkdownDescription.Builder().markdown(synopsis?.text).build()
            rating = SManga.Rating.of(card.rating, max = 10)
            extraInfo = listOf(SManga.ExtraInfo("Year", card.year?.toString()))
            externalLinks = links?.findLinks().orEmpty()
            trackers = externalLinks.toTrackers()
            altTitles = listOfNotNull(card.altTitle, card.native) + ldJson?.alternateName.orEmpty()
        }
    }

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

    // The links end in the tracker's id, apart from Kitsu's, which end in a slug
    private fun List<SManga.ExternalLink>.toTrackers(): SManga.Trackers {
        val ids = associate { it.label to it.url?.toHttpUrl()?.pathSegments?.last() }
        return SManga.Trackers(
            aniList = ids["AniList"],
            mangaBaka = ids["MangaBaka"],
            // Base 36 in links, decimal in the API
            mangaUpdates = ids["MangaUpdates"]?.toLongOrNull(36)?.toString(),
            myAnimeList = ids["MyAnimeList"],
            animePlanet = ids["Anime-Planet"],
        )
    }

    private suspend fun fetchChapters(id: String): ChaptersDto = client.get("$baseUrl/api/chapters/$id", Fetch.XHR.from("/manga/$id")).parseAs()

    // One entry per group and chapter, like the site's list
    private suspend fun chapterList(id: String): List<SChapter> {
        val data = fetchChapters(id)
        val hiddenGroups = commaList(PREF_HIDDEN_GROUPS)
        val uploads = data.chapters.filterNot { chapter -> hiddenGroups.any(chapter::isFromGroup) }
        val listed = uploads.filterNot(ChapterDto::alt)
        val list = when (preferences.getString(PREF_CHAPTER_LIST, ONE_PER_GROUP)) {
            ONE_PER_CHAPTER -> {
                val preferredGroups = commaList(PREF_PREFERRED_GROUPS, DEFAULT_PREFERRED_GROUPS)
                // Likes only break ties, the site ignores a failed request too
                val likes = client.get("$baseUrl/api/chapter-likes/$id", Fetch.XHR.from("/manga/$id"), ensureSuccess = false)
                    .use { if (it.isSuccessful) it.parseAs<ChapterLikesDto>().likes else emptyMap() }
                listed.groupBy { it.key(data.numbersReset) }.values.map { same ->
                    same.sortedWith(
                        compareBy<ChapterDto> { chapter -> preferredGroups.indexOfFirst(chapter::isFromGroup).takeIf { it >= 0 } ?: preferredGroups.size }
                            .thenByDescending { likes[it.id] ?: 0 },
                    ).first()
                }
            }
            ALL_UPLOADS -> uploads
            else -> listed
        }
        return list.reversed().map { it.toSChapter() }
    }

    private fun commaList(key: String, default: String = "") = preferences.getString(key, default).orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read/${chapter.url}"

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = mangaId(manga)
        return client.get("$baseUrl/api/similar/$id", Fetch.XHR.from("/manga/$id")).parseAs<MangaListDto>().items.map { it.toSManga(imageUrl, englishCovers) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.startsWith("/")) throw Exception("Refresh the chapter list")
        val pages = chapter.memo["pages"]?.intOrNull
            ?: fetchChapters(chapter.url.substringBefore("~")).chapters.find { it.id == chapter.url }?.pages
            ?: throw Exception("This upload is no longer available")
        return List(pages) { index -> Page(index, imageUrl = "$imageUrl/api/page/${chapter.url}/data/$index") }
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
