package eu.kanade.tachiyomi.extension.all.namicomi

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.extension.all.namicomi.dto.AbstractTagDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.ChapterListDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.ContentRatingDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.CoverArtDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.EntityAccessMapDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.EntityAccessRequestDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.EntityAccessRequestItemDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.EntityDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.MangaDataDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.MangaDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.MangaListDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.OrganizationDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.PageListDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.PaginatedResponseDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.RatingDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.RefreshTokenResponse
import eu.kanade.tachiyomi.extension.all.namicomi.dto.StatsDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.StatusDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.TagDto
import eu.kanade.tachiyomi.extension.all.namicomi.dto.Token
import eu.kanade.tachiyomi.extension.all.namicomi.dto.UnknownEntity
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getBooleanOrNull
import keiyoushi.utils.getLocalStorage
import keiyoushi.utils.getPreferences
import keiyoushi.utils.jsonInstance
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.plus
import kotlinx.serialization.modules.polymorphic
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.Locale
import kotlin.collections.orEmpty
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class NamiComi :
    KeiSource(),
    ConfigurableSource {

    private val domain get() = baseUrl.toHttpUrl().host
    private val apiUrl get() = "https://api.$domain"
    private val cdnUrl get() = "https://uploads.$domain"

    private val extLang: String
        get() = when (lang) {
            "zh-Hans" -> "zh-hans"
            "zh-Hant" -> "zh-hant"
            "pt-BR" -> "pt-br"
            "pt" -> "pt-pt"
            "es" -> "es-es"
            else -> lang
        }

    private val json = Json(jsonInstance) {
        serializersModule += SerializersModule {
            polymorphic(EntityDto::class) {
                defaultDeserializer { UnknownEntity.serializer() }
            }
        }
    }

    private val preferences = getPreferences()

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { !it.encodedPath.contains("/covers/") }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$apiUrl/title/search".toHttpUrl().newBuilder()
            .addQueryParameter("order[views]", "desc")
            .addQueryParameter("availableTranslatedLanguages[]", extLang)
            .addQueryParameter("limit", MANGA_LIMIT.toString())
            .addQueryParameter("offset", (MANGA_LIMIT * (page - 1)).toString())
            .addCommonIncludeParameters()
            .addCommonTypeParameters()
            .build()
        val response = client.get(url, Fetch.XHR)

        return mangaListParse(response)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$apiUrl/title/search".toHttpUrl().newBuilder()
            .addQueryParameter("order[publishedAt]", "desc")
            .addQueryParameter("availableTranslatedLanguages[]", extLang)
            .addQueryParameter("limit", MANGA_LIMIT.toString())
            .addQueryParameter("offset", (MANGA_LIMIT * (page - 1)).toString())
            .addCommonIncludeParameters()
            .addCommonTypeParameters()
            .build()
        val response = client.get(url, Fetch.XHR)

        return mangaListParse(response)
    }

    private fun mangaListParse(response: Response): MangasPage {
        val mangaListDto = response.parseAs<MangaListDto>(json)
        val mangaList = mangaListDto.data.map { it.toSManga() }

        return MangasPage(mangaList, mangaListDto.meta.hasNextPage)
    }

    private fun MangaDataDto.toSManga(): SManga {
        val attr = attributes!!
        val extLocale = Locale.forLanguageTag(extLang)

        return SManga.create().apply {
            url = id
            description = attr.description[lang] ?: attr.description["en"]
            author = relationships
                .filterIsInstance<OrganizationDto>()
                .mapNotNull { it.attributes?.name }
                .distinct()
                .joinToString()
            status = when (attr.publicationStatus) {
                StatusDto.ONGOING -> SManga.Status.ONGOING
                StatusDto.CANCELLED -> SManga.Status.CANCELLED
                StatusDto.COMPLETED -> SManga.Status.COMPLETED
                StatusDto.HIATUS -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            }
            genres = buildList {
                val genresMap = relationships
                    .filterIsInstance<AbstractTagDto>()
                    .groupBy({ it.attributes!!.group }) { tagDto ->
                        tagDto.attributes!!.name[extLang] ?: tagDto.attributes!!.name["en"]
                    }
                    .mapValues { it.value.filterNotNull().sorted() }

                arrayOf("content-warnings", "format", "genre", "theme")
                    .flatMapTo(this) { genresMap[it].orEmpty() }

                attr.contentRating
                    .takeIf { it != ContentRatingDto.SAFE }
                    ?.also { add("Content Rating: $it") }

                attr.originalLanguage
                    ?.let { Locale.forLanguageTag(it) }
                    ?.getDisplayName(extLocale)
                    ?.replaceFirstChar { it.uppercase(extLocale) }
                    ?.also { add(it) }
            }

            originalLanguage = attr.originalLanguage?.let { Locale.forLanguageTag(it).toLanguageTag() }
            contentRating = when (attr.contentRating) {
                ContentRatingDto.SAFE -> SManga.ContentRating.Everyone
                ContentRatingDto.MATURE -> SManga.ContentRating.Mature
                ContentRatingDto.RESTRICTED -> SManga.ContentRating.Adults
                null -> null
            }
            readingMode = when (attr.readingMode) {
                "vls" -> SManga.ReadingMode.LongStrip
                "ltr" -> SManga.ReadingMode.LeftToRight
                "rtl" -> SManga.ReadingMode.RightToLeft
                else -> null
            }
            banner = attr.bannerFileName?.let { "$cdnUrl/media/manga/$id/banner/$it.1920.jpg" }
            extraInfo = listOf(SManga.ExtraInfo("Year", attr.year?.toString()))

            attributes.title.let { titleMap ->
                title = titleMap[extLang] ?: titleMap["en"] ?: titleMap.values.first()
                altTitles = titleMap.values.toList()
            }

            relationships
                .filterIsInstance<CoverArtDto>()
                .firstOrNull()
                ?.attributes?.fileName
                ?.also { coverFileName ->
                    val coverSuffix = preferences.coverQuality
                    thumbnailUrl = when (!coverSuffix.isNullOrEmpty()) {
                        true -> "$cdnUrl/covers/$id/$coverFileName$coverSuffix"
                        else -> "$cdnUrl/covers/$id/$coverFileName"
                    }
                }
        }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/title/search".toHttpUrl().newBuilder().apply {
            addQueryParameter("limit", MANGA_LIMIT.toString())
            addQueryParameter("offset", (MANGA_LIMIT * (page - 1)).toString())
            addCommonIncludeParameters()
            addCommonTypeParameters()

            query.replace(whitespaceRegex, " ").trim().takeIf { it.isNotBlank() }?.also {
                addQueryParameter("title", it)
            }

            filters.filterIsInstance<UrlQueryFilter>()
                .forEach { filter -> filter.addQueryParameter(this, extLang) }
        }.build()

        val response = client.get(url, Fetch.XHR)

        return mangaListParse(response)
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val groupOrder = listOf("content-warnings", "format", "genre", "theme")

        val tags = client.get("$apiUrl/title/tags", Fetch.XHR)
            .parseAs<PaginatedResponseDto<TagDto>>(json).data
            .groupBy { it.attributes!!.group }
            .filterKeys { it in groupOrder }
            .mapValues { (_, tagList) ->
                tagList
                    .map { it.id to (it.attributes!!.name[extLang] ?: it.attributes.name["en"]!!) }
                    .sortedBy { it.second }
            }
            .toList()
            .sortedBy { groupOrder.indexOf(it.first) }
            .toMap()

        return tags.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>(
            HasAvailableChaptersFilter(),
            ContentRatingList(),
            StatusList(),
            SortFilter(),
        )

        data?.parseAs<Map<String, List<Pair<String, String>>>>()?.also { tagGroups ->
            filters.add(TagsFilterMode())
            val mapping = mapOf(
                "content-warnings" to "Content",
                "format" to "Format",
                "genre" to "Genre",
                "theme" to "Theme",
            )
            tagGroups.forEach { (group, tags) ->
                filters.add(
                    TagList(mapping[group]!!, tags.map { Tag(it.first, it.second) }),
                )
            }
        }

        return FilterList(filters)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (
            (url.host != domain) ||
            (url.pathSize < 3) ||
            (url.pathSegments[0] != extLang) ||
            (url.pathSegments[1] != "title")
        ) {
            return null
        }

        val slug = url.pathSegments[2]

        return getMangaUpdate(
            manga = SManga.create().apply {
                this.url = slug
            },
            chapters = emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga()
    }

    override val supportRelatedMangasBySearch = true

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/$extLang/title/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) getMangaDetails(manga) else manga
        },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getMangaDetails(manga: SManga): SManga = coroutineScope {
        val url = "$apiUrl/title/${manga.url}".toHttpUrl().newBuilder()
            .addCommonIncludeParameters()
            .build()

        val stats = async { client.get("$apiUrl/statistics/title/${manga.url}", Fetch.XHR).parseAs<StatsDto>(json) }
        val rating = async { client.get("$apiUrl/title/${manga.url}/rating", Fetch.XHR).parseAs<RatingDto>(json) }
        val details = client.get(url, Fetch.XHR).parseAs<MangaDto>(json).data?.toSManga() ?: manga

        details.apply {
            stats.await().data?.attributes?.also { this.stats = it.toStats() }
            this.rating = rating.await().data?.attributes?.toRating()
        }
    }

    private suspend fun getChapterList(mangaId: String): List<SChapter> {
        val firstPage = client.get(chapterListUrl(mangaId, 0), Fetch.XHR).parseAs<ChapterListDto>(json)

        val limit = firstPage.meta.limit
        val total = firstPage.meta.total

        val remainingPages = coroutineScope {
            (limit until total step limit).map { offset ->
                async {
                    client.get(chapterListUrl(mangaId, offset), Fetch.XHR).parseAs<ChapterListDto>(json)
                }
            }.awaitAll()
        }

        val chapters = (listOf(firstPage) + remainingPages)
            .flatMap { it.data }
            .toMutableList()

        if (chapters.isEmpty()) {
            return emptyList()
        }

        val free = accessibleChapters(chapters.map { it.id })
        val gated = chapters.map { it.id }.filterNot(free::contains)
        // the login is only read for a title that has locked chapters
        val headers = if (gated.isEmpty()) null else authHeaders()
        val unlocked = if (headers?.get("Authorization") == null) emptySet() else accessibleChapters(gated, headers)

        return chapters.mapNotNull {
            val access = when (it.id) {
                in free -> SChapter.ContentAccess.Open
                in unlocked -> SChapter.ContentAccess.Unlocked
                else -> SChapter.ContentAccess.Locked
            }

            if (access == SChapter.ContentAccess.Locked && !preferences.showLockedChapters) {
                return@mapNotNull null
            }

            val attr = it.attributes!!

            SChapter.create().apply {
                url = it.id
                name = buildString {
                    attr.volume?.takeIf(String::isNotBlank)?.also { vol ->
                        append("Vol.", vol)
                    }
                    attr.chapter?.takeIf(String::isNotBlank)?.also { chapterNumber ->
                        if (isNotBlank()) {
                            append(" ")
                        }
                        append("Ch.", chapterNumber)
                    }
                    attr.name?.takeIf(String::isNotBlank)?.also { chapterName ->
                        if (isNotBlank()) {
                            append(" - ")
                        }
                        append(chapterName)
                    }
                }
                dateUpload = Instant.tryParse(attr.publishAt)
                volume = attr.volume?.toIntOrNull()
                number = attr.chapter?.toDoubleOrNull()
                thumbnail = attr.avatarFileName?.let { avatar ->
                    SChapter.Thumbnail("$cdnUrl/media/chapter/${it.id}/avatar/$avatar.512.jpg", 1.5)
                }
                note = attr.authorsNote?.takeIf(String::isNotBlank)
                contentAccess = access
                if (access != SChapter.ContentAccess.Open) {
                    memo = buildJsonObject {
                        put("needs_auth", true)
                    }
                }
            }
        }
    }

    private suspend fun accessibleChapters(chapterIds: List<String>, headers: Headers = this.headers): Set<String> = coroutineScope {
        chapterIds.chunked(200).map { ids ->
            async {
                val body = EntityAccessRequestDto(
                    entities = ids.map { EntityAccessRequestItemDto(it, "chapter") },
                ).toJsonRequestBody(json)

                client.post("$apiUrl/gating/check", headers, Fetch.XHR, body)
                    .parseAs<EntityAccessMapDto>(json)
                    .data?.attributes?.map.orEmpty()
                    .filterValues { it }.keys
            }
        }.awaitAll().flatten().toSet()
    }

    private fun chapterListUrl(mangaId: String, offset: Int): HttpUrl = "$apiUrl/chapter".toHttpUrl().newBuilder()
        .addQueryParameter("titleId", mangaId)
        .addQueryParameter("includes[]", "organization")
        .addQueryParameter("limit", "200")
        .addQueryParameter("offset", offset.toString())
        .addQueryParameter("translatedLanguages[]", extLang)
        .addQueryParameter("order[volume]", "desc")
        .addQueryParameter("order[chapter]", "desc")
        .build()

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/$extLang/chapter/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val needsAuth = chapter.memo.getBooleanOrNull("needs_auth") ?: false

        val url = "$apiUrl/images/chapter/${chapter.url}?newQualities=true"

        val response = if (needsAuth) {
            client.get(url, authHeaders(recheck = true), Fetch.XHR, ensureSuccess = false)
        } else {
            client.get(url, Fetch.XHR, ensureSuccess = false).let {
                if (it.code == 402) {
                    it.close()
                    client.get(url, authHeaders(recheck = true), Fetch.XHR, ensureSuccess = false)
                } else {
                    it
                }
            }
        }

        if (!response.isSuccessful) {
            throw when (response.code) {
                402 -> when {
                    token == null ->
                        Exception("Login via WebView")
                    else ->
                        Exception("Purchase the chapter on the website")
                }
                else -> HttpException(response.code)
            }
        }

        val data = response.parseAs<PageListDto>(json).data
            ?: return emptyList()

        val hash = data.hash
        val prefix = "${data.baseUrl}/chapter/${chapter.url}/$hash"

        return if (preferences.useDataSaver) {
            data.low.mapIndexed { idx, it -> Page(idx, imageUrl = prefix + "/low/${it.filename}") }
        } else {
            data.source.mapIndexed { idx, it -> Page(idx, imageUrl = prefix + "/source/${it.filename}") }
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = "${COVER_QUALITY_PREF}_$extLang"
            title = "Cover quality"
            entries = arrayOf("Original", "Medium", "Low")
            entryValues = arrayOf("", ".512.jpg", ".256.jpg")
            setDefaultValue("")
            summary = "%s"
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = "${DATA_SAVER_PREF}_$extLang"
            title = "Data saver"
            summary = "Enables smaller, more compressed images"
            setDefaultValue(false)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = "${SHOW_LOCKED_CHAPTERS_PREF}_$extLang"
            title = "Show locked/paywalled chapters"
            summary = "Display chapters that require an account with a premium subscription"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private fun HttpUrl.Builder.addCommonIncludeParameters() = apply {
        addQueryParameter("includes[]", "cover_art")
        addQueryParameter("includes[]", "organization")
        addQueryParameter("includes[]", "tag")
        addQueryParameter("includes[]", "primary_tag")
        addQueryParameter("includes[]", "secondary_tag")
    }

    private fun HttpUrl.Builder.addCommonTypeParameters() = apply {
        addQueryParameter("types[]", "manhua")
        addQueryParameter("types[]", "manwha")
        addQueryParameter("types[]", "manga")
        addQueryParameter("types[]", "comic")
    }

    private val SharedPreferences.coverQuality
        get() = getString("${COVER_QUALITY_PREF}_$extLang", "")

    private val SharedPreferences.useDataSaver
        get() = getBoolean("${DATA_SAVER_PREF}_$extLang", false)

    private val SharedPreferences.showLockedChapters
        get() = getBoolean("${SHOW_LOCKED_CHAPTERS_PREF}_$extLang", false)

    // Every use restarts LOGIN_GRACE, so a library update opens the WebView once. With [recheck], being logged out
    // isn't remembered: a login made after an error counts at once.
    private suspend fun login(recheck: Boolean) = mutex.withLock {
        val isFresh = tokenUsedAt?.let { it.elapsedNow() < LOGIN_GRACE } ?: false
        if (!isFresh || (recheck && token == null)) {
            val stored = getLocalStorage(baseUrl, "namicomi.user:https://auth.namicomi.com/realms/namicomi:namicomi-frontend")
            // when the WebView's is the same as before, ours may have been refreshed since
            if (stored != storedToken) {
                storedToken = stored
                token = stored?.parseAs()
            }
        }
        tokenUsedAt = TimeSource.Monotonic.markNow()

        val current = token ?: return@withLock

        current.refreshExpires?.let {
            if (Clock.System.now() > it) {
                cleanUpToken()
                return@withLock
            }
        }

        if (Clock.System.now().plus(30.seconds) > current.expires) {
            val body = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", current.refreshToken)
                .add("scope", current.scope)
                .add("client_id", "namicomi-frontend")
                .build()

            val response = client.post(
                "https://auth.$domain/realms/namicomi/protocol/openid-connect/token",
                Fetch.XHR,
                body,
                ensureSuccess = false,
            )

            if (response.isSuccessful) {
                val refresh = response.parseAs<RefreshTokenResponse>()
                token = current.copy(
                    accessToken = refresh.accessToken,
                    refreshToken = refresh.refreshToken,
                    expiresAt = refresh.expires.epochSeconds,
                    refreshExpiresAt = refresh.refreshExpires?.epochSeconds,
                )
            } else {
                cleanUpToken()
            }
        }
    }

    private suspend fun cleanUpToken() {
        token = null
        runWebView(10.seconds) {
            onPageFinished {
                evaluateJs("""localStorage.removeItem("namicomi.user:https://auth.namicomi.com/realms/namicomi:namicomi-frontend")""")
                resolve(Unit)
            }
            loadData(baseUrl, "")
        }
    }

    private suspend fun authHeaders(recheck: Boolean = false): Headers {
        login(recheck)

        return headersBuilder().apply {
            token?.also {
                add("Authorization", "Bearer ${it.accessToken}")
            }
        }.build()
    }

    // The login is the same for every language's source
    companion object {
        private val LOGIN_GRACE = 1.minutes

        private val mutex = Mutex()
        private var token: Token? = null
        private var storedToken: String? = null
        private var tokenUsedAt: TimeMark? = null
    }
}

const val MANGA_LIMIT = 20
private val whitespaceRegex = "\\s+".toRegex()
private const val COVER_QUALITY_PREF = "thumbnailQuality"
private const val DATA_SAVER_PREF = "dataSaver"
private const val SHOW_LOCKED_CHAPTERS_PREF = "showLockedChapters"
