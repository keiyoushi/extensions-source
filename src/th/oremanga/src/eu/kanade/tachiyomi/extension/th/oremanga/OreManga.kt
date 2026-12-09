package eu.kanade.tachiyomi.extension.th.oremanga

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException
import kotlin.time.Instant

@Source
abstract class OreManga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::descrambleImage)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSeriesList(page, "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSeriesList(page, "latest")

    private suspend fun getSeriesList(page: Int, sort: String): MangasPage {
        val url = "$baseUrl/api/v1/series".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("page", page.toString())
            .build()
        val data = client.get(url, Fetch.XHR).parseAs<SeriesListDto>()
        return MangasPage(data.items.map { it.toSManga() }, data.hasMore)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstance<SortFilter>().selected
        val type = filters.firstInstance<TypeFilter>().selected
        val status = filters.firstInstance<StatusFilter>().selected
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty().filter { it.state }.joinToString(",") { it.slug }

        // The search API answers nothing unless given a query or a filter.
        if (query.isBlank() && type.isEmpty() && status.isEmpty() && genres.isEmpty()) {
            return getSeriesList(page, sort)
        }

        val url = "$baseUrl/api/v1/search".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            if (type.isNotEmpty()) addQueryParameter("type", type)
            if (genres.isNotEmpty()) addQueryParameter("genre", genres)
            if (status.isNotEmpty()) addQueryParameter("status", status)
            addQueryParameter("sort", sort)
            addQueryParameter("page", page.toString())
        }.build()
        val data = client.get(url, Fetch.XHR).parseAs<SearchDto>()
        return MangasPage(data.hits.map { it.toSManga() }, data.hasMore)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        // The old WordPress site used /series/<slug>/, which the new one still redirects.
        if (url.pathSegments.getOrNull(0) !in listOf("manga", "series")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        return getSeries(slug).toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url.trimEnd('/').substringAfterLast('/'))
        val chapterList = series.chapters.map { chapter ->
            val number = chapter.number.toFloat().toString().removeSuffix(".0")
            SChapter.create().apply {
                url = "/manga/${series.slug}/chapter-$number"
                name = "ตอนที่ $number" + (chapter.title?.let { " - $it" } ?: "")
                chapterNumber = number.toFloat()
                dateUpload = Instant.tryParse(chapter.publishedAt)
            }
        }
        return SMangaUpdate(series.toSManga(), chapterList)
    }

    private suspend fun getSeries(slug: String): SeriesDto = client.get("$baseUrl/api/v1/series/$slug", Fetch.XHR).parseAs()

    private fun SeriesDto.toSManga() = SManga.create().apply {
        url = "/manga/$slug"
        title = titleTh
        thumbnailUrl = cover
        genre = (genres.map { it.name } + type.replaceFirstChar(Char::uppercase)).distinct().joinToString()
        status = when (this@toSManga.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        val altTitles = listOfNotNull(titleEn, titleOriginal).filter { it.isNotBlank() && it != titleTh }.distinct()
        description = listOfNotNull(
            synopsis?.takeIf(String::isNotBlank),
            altTitles.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "ชื่ออื่น:\n"),
        ).joinToString("\n\n")
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val slug = chapter.url.substringAfter("/manga/").substringBefore('/')
        val number = chapter.url.substringAfterLast("/chapter-")
        val data = client.get("$baseUrl/api/v1/series/$slug/chapters/$number", Fetch.XHR.from(chapter.url))
            .parseAs<ChapterPagesDto>()
        return data.pages.mapIndexed { i, page ->
            val puzzle = page.puzzle
            val imageUrl = if (puzzle == null) {
                page.src
            } else {
                "${page.src}#${puzzle.tw},${puzzle.th};" + puzzle.tiles.joinToString(";") { it.joinToString(",") }
            }
            Page(i, imageUrl = imageUrl)
        }
    }

    private fun descrambleImage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val puzzle = request.url.fragment?.split(';')?.map { part -> part.split(',').map(String::toInt) }
            ?: return chain.proceed(request)
        val (tileWidth, tileHeight) = puzzle.first()

        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val image = response.use { BitmapFactory.decodeStream(it.body.byteStream()) }
            ?: throw IOException("Failed to decode image")
        val result = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        // The tiles need not cover the image (1421 px tall in 284 px rows); the site's reader draws it whole underneath.
        canvas.drawBitmap(image, 0f, 0f, null)
        puzzle.drop(1).forEach { (srcX, srcY, destX, destY) ->
            canvas.drawBitmap(
                image,
                Rect(srcX, srcY, srcX + tileWidth, srcY + tileHeight),
                Rect(destX, destY, destX + tileWidth, destY + tileHeight),
                null,
            )
        }
        image.recycle()

        val output = Buffer()
        result.compress(Bitmap.CompressFormat.JPEG, 90, output.outputStream())
        result.recycle()
        return response.newBuilder()
            .removeHeader("Content-Length")
            .removeHeader("Content-Type")
            .body(output.asResponseBody(JPEG, output.size))
            .build()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/v1/genres", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreDto>>().orEmpty().map { Genre(it.slug, it.name) }
        return FilterList(
            listOfNotNull(
                SortFilter(),
                TypeFilter(),
                StatusFilter(),
                genres.takeIf { it.isNotEmpty() }?.let(::GenreFilter),
            ),
        )
    }

    companion object {
        private val JPEG = "image/jpeg".toMediaType()
    }
}
