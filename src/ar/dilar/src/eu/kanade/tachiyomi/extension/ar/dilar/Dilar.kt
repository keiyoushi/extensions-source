package eu.kanade.tachiyomi.extension.ar.dilar

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Dilar : KeiSource() {

    private val crypto = ResponseCrypto()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val response = client.get("$baseUrl/api/rankings", Fetch.XHR)
        val data = response.parseAs<RankingsDto>()
        val entries = data.topSeries
            .filterNot { it.isNovel() }
            .map { it.toSManga() }
        return MangasPage(entries, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val response = client.get("$baseUrl/api/series?page=$page", Fetch.XHR)
        val data = response.parseAs<SeriesListDto>()
        val entries = data.series
            .filterNot { it.isNovel() }
            .map { it.toSManga() }
        return MangasPage(entries, data.hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val type = filters.firstInstanceOrNull<TypeFilter>()
        val categories = filters.filterIsInstance<CategoryFilter>()
        val body = SearchRequestDto(
            query = query,
            page = page,
            seriesType = IncludeExcludeDto(type?.included.orEmpty(), type?.excluded.orEmpty() + NOVEL_TYPE),
            categories = IncludeExcludeDto(
                categories.flatMap { it.included }.map(String::toInt),
                categories.flatMap { it.excluded }.map(String::toInt),
            ),
            oneshot = filters.firstInstanceOrNull<OneshotFilter>()?.state ?: false,
            storyStatus = IncludeExcludeDto(filters.firstInstanceOrNull<StoryStatusFilter>()?.checked.orEmpty(), emptyList()),
            translationStatus = IncludeExcludeDto(filters.firstInstanceOrNull<TranslationStatusFilter>()?.checked.orEmpty(), emptyList()),
            over17 = filters.firstInstanceOrNull<Over17Filter>()?.toValue(),
        ).toJsonRequestBody()
        val response = client.post("$baseUrl/api/search/filter", Fetch.XHR, body)
        val data = response.parseAs<SearchListDto>()

        return MangasPage(data.rows.map { it.toSManga() }, data.hasNextPage)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$baseUrl/api/categories", Fetch.XHR)
        .parseAs<List<CategoryGroupDto>>()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOf(
            TypeFilter(),
            StoryStatusFilter(),
            TranslationStatusFilter(),
            OneshotFilter(),
            Over17Filter(),
        ) + data?.parseAs<List<CategoryGroupDto>>().orEmpty().map { group ->
            CategoryFilter(group.name, group.categories.map { it.name to it.id })
        },
    )

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() !in SERIES_PATHS) return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        val series = fetchSeries(id.toString()).takeUnless { it.isNovel() } ?: return null
        return series.toSManga().apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = manga@{
            if (!fetchDetails) return@manga manga
            fetchSeries(manga.getMangaId()).toSManga()
        },
        chapters = chapters@{
            if (!fetchChapters) return@chapters chapters
            client.get("$baseUrl/api/series/${manga.getMangaId()}/chapters", Fetch.XHR)
                .parseAs<ChapterListDto>().chapters
                .flatMap { chapter -> chapter.releases.map { it.toSChapter(chapter, manga.url) } }
        },
    )

    private suspend fun fetchSeries(id: String): SeriesDto = client.get("$baseUrl/api/series/$id", Fetch.XHR)
        .parseAs<SeriesDto>()

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("reader")
        .addPathSegments(chapter.url.substringBeforeLast("#"))
        .addQueryParameter("release", chapter.url.substringAfterLast("#"))
        .build()
        .toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val releaseId = chapter.url.substringAfterLast("#")
        val fetch = Fetch.XHR.from(getChapterUrl(chapter))
        val freeUnlock = client.post("$baseUrl/api/chapters/$releaseId/unlock/free", fetch, EMPTY_BODY, ensureSuccess = false)

        val (release, assets) = when {
            // Locked behind the uploader's shortener link
            freeUnlock.code == 409 -> {
                freeUnlock.close()
                val release = fetchRelease(releaseId, "X-Unlock-Token", unlockByLink(releaseId, fetch), fetch)
                release to AssetsDto(release.pages!!, release.storageKey!!)
            }
            !freeUnlock.isSuccessful -> freeUnlock.throwUnlockError()
            else -> {
                val token = freeUnlock.parseAs<UnlockDto>().token
                val release = fetchRelease(releaseId, "X-Unlock-Free-Chapter", token, fetch)
                release to crypto.decryptAssets(release.assetsEnc!!, token, release.mediaToken).parseAs<AssetsDto>()
            }
        }

        val imageBaseUrl = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("uploads/releases/${assets.storageKey}/hq")
            .build()
        return assets.pages.sortedBy { it.order }.mapIndexed { index, page ->
            val imageUrl = imageBaseUrl.newBuilder()
                .addPathSegment(page.url)
                .addQueryParameter("t", release.mediaToken)
                .build()
            Page(index, imageUrl = imageUrl.toString())
        }
    }

    // The uploader's shortener link: the site accepts the claim once its hop time has passed
    private suspend fun unlockByLink(releaseId: String, fetch: Fetch): String {
        val start = client.post("$baseUrl/api/chapters/$releaseId/unlock/start", fetch, EMPTY_BODY, ensureSuccess = false)
            .also { if (!it.isSuccessful) it.throwUnlockError() }
            .parseAs<LinkUnlockStartDto>()
        val ref = SHORTENER_REF_REGEX.find(start.shortenerUrl)!!.groupValues[1]
        delay(LINK_HOP_TIME)
        return client.post("$baseUrl/api/chapters/$releaseId/unlock/claim", fetch, LinkUnlockClaimDto(start.grant, ref).toJsonRequestBody(), ensureSuccess = false)
            .also { if (!it.isSuccessful) it.throwUnlockError() }
            .parseAs<UnlockDto>().token
    }

    private fun Response.throwUnlockError(): Nothing {
        if (header("Content-Type")?.startsWith("application/json") != true) {
            close()
            throw HttpException(code)
        }
        throw when (val error = parseAs<ApiErrorDto>().code) {
            null -> HttpException(code)
            "RATE_LIMITED" -> Exception("طلبات كثيرة، انتظر قليلًا ثم أعد المحاولة")
            else -> Exception("تعذّر فتح الفصل ($error)، افتحه في WebView")
        }
    }

    private suspend fun fetchRelease(releaseId: String, unlockHeader: String, unlockToken: String, fetch: Fetch): ReleaseContentDto {
        val releaseHeaders = headersBuilder()
            .set("X-DH-Pub", crypto.publicKey)
            .set(unlockHeader, unlockToken)
            .build()
        // Encrypted to this instance's key pair
        return client.get("$baseUrl/api/chapters/$releaseId", releaseHeaders, fetch, CacheControl.FORCE_NETWORK)
            .parseAs<EnvelopeDto>()
            .let(crypto::decrypt)
            .parseAs<ReleaseContentDto>()
    }

    private fun SManga.getMangaId(): String = this.url.substringBeforeLast("/")

    fun createThumbnail(mangaId: String, cover: String): String {
        val thumbnail = "large_${cover.substringBeforeLast(".")}.webp"

        return "$baseUrl/uploads/manga/cover/$mangaId/$thumbnail"
    }

    companion object {
        const val NOVEL_TYPE = "99"
        private val SERIES_PATHS = setOf("series", "reader")
        private val EMPTY_BODY = JsonObject(emptyMap()).toJsonRequestBody()
        private val LINK_HOP_TIME = 6.seconds
        private val SHORTENER_REF_REGEX = Regex("""/r/\d+\?ref=([\w-]+)""")
    }
}
