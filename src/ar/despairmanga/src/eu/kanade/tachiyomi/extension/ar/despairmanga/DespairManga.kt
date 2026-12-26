package eu.kanade.tachiyomi.extension.ar.despairmanga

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class DespairManga : KeiSource() {
    private val apiUrl get() = "$baseUrl/supabase-api/rest/v1"

    private val apiHeaders: Headers
        get() = headers.newBuilder()
            .set("apikey", ANON_KEY)
            .set("Authorization", "Bearer $ANON_KEY")
            .build()

    override suspend fun getPopularMangaList(page: Int) = getWorks(page, "views_count.desc")

    override suspend fun getLatestMangaList(page: Int) = getWorks(page, "updated_at.desc")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val term = query.trim().replace("\\", "\\\\").replace("\"", "\\\"")
        return getWorks(page, "views_count.desc") {
            addQueryParameter("or", "(title_ar.ilike.\"*$term*\",title_en.ilike.\"*$term*\")")
        }
    }

    private suspend fun getWorks(
        page: Int,
        order: String,
        filter: HttpUrl.Builder.() -> Unit = {},
    ): MangasPage {
        val url = "$apiUrl/manga_works".toHttpUrl().newBuilder()
            .addQueryParameter("select", WORK_COLUMNS)
            .apply(filter)
            .addQueryParameter("order", order)
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", ((page - 1) * PAGE_SIZE).toString())
            .build()
        val works = client.get(url, apiHeaders, Fetch.XHR).parseAs<List<WorkDto>>()
        return MangasPage(works.map { it.toSManga() }, works.size == PAGE_SIZE)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = SERIES_PATH_REGEX.find(url.encodedPath)?.groupValues?.get(1) ?: return null
        return getWork(slug)?.toSManga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.slug}"

    // entries saved by the old WordPress source still use /manga/{slug}/ as url
    private val SManga.slug get() = baseUrl.toHttpUrl().resolve(url)!!.pathSegments.last { it.isNotEmpty() }

    private suspend fun getWork(slug: String): WorkDto? {
        val url = "$apiUrl/manga_works".toHttpUrl().newBuilder()
            .addQueryParameter("select", WORK_COLUMNS)
            .addQueryParameter("or", "(slug.eq.\"$slug\",id.eq.\"$slug\")")
            .addQueryParameter("limit", "1")
            .build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<List<WorkDto>>().firstOrNull()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug
        val cachedId = manga.memo[WORK_ID]?.stringOrNull
        val resolved = if (fetchChapters && cachedId == null) getWork(slug) ?: throw Exception("Series not found") else null
        return SMangaUpdate(
            manga = {
                val work = resolved ?: if (fetchDetails) getWork(slug) ?: throw Exception("Series not found") else null
                work?.toSManga() ?: manga
            },
            chapters = { if (fetchChapters) getChapters(cachedId ?: resolved!!.id, slug) else chapters },
        )
    }

    private suspend fun getChapters(workId: String, slug: String): List<SChapter> {
        val url = "$apiUrl/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,chapter_number,title,team,is_free,created_at,views_count")
            .addQueryParameter("work_id", "eq.$workId")
            .addQueryParameter("order", "chapter_number.desc,id.desc")
            .build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<List<ChapterDto>>().map { it.toSChapter(slug) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // chapters saved by the old WordPress source have no chapter id
        val chapterId = chapter.memo[CHAPTER_ID]?.stringOrNull ?: throw Exception("Refresh chapter list")
        val url = "$apiUrl/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("select", "pages")
            .addQueryParameter("id", "eq.$chapterId")
            .build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<List<PagesDto>>()
            .firstOrNull()?.pages.orEmpty()
            .mapIndexed { i, imageUrl -> Page(i, imageUrl = imageUrl) }
    }

    companion object {
        const val WORK_ID = "workId"
        const val CHAPTER_ID = "id"
        private const val ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiIsImlzcyI6InN1cGFiYXNlIiwiaWF0IjoxNzkwMzczMDE4LCJleHAiOjE5NDgwNTMwMTh9.xYgAlC_9SuUCdzdff6wBYGWzYFmAI9apP_mk4DCPaVI"
        private const val WORK_COLUMNS = "id,slug,title_ar,title_en,cover_url,genres,synopsis,status,author_or_studio,release_year,views_count,likes_count,rating_avg,rating_count"
        private const val PAGE_SIZE = 24

        // "/series/<type>/<slug>-<code>", the type and the code being optional
        private val SERIES_PATH_REGEX = Regex("""^/series/(?:(?:manga|manhwa)/)?([\w-]+?)(?:-\d{6}[a-z])?(?:/|$)""")
    }
}
