package eu.kanade.tachiyomi.extension.zh.yibenmanhua

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val BASE_URL = "https://yibenmanhua.com"

@Source
abstract class Yibenmanhua : KeiSource() {

    override suspend fun getPopularManga(page: Int): MangasPage = getList(page, 0, 0, 0, 0)

    override suspend fun getLatestUpdates(page: Int): MangasPage = getList(page, 0, 0, 0, 3)

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val dto = client.get(
            "$BASE_URL/api/cartoon/searchList?keyword=$query",
            Fetch.XHR,
        ).parseAs<SearchDto>()
        val maxPage = dto.data.maxPage.toIntOrNull() ?: 0
        return MangasPage(
            dto.data.list.map { it.toSManga() },
            page < maxPage,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != BASE_URL.toHttpUrl().host) return null
        val path = url.pathSegments
        if (path.size < 2 || path[0] != "comic") return null
        return getMangaDetails(SManga.create().apply { this.url = path[1] })
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val cartoonId = chapter.memo.get("cartoon_id")?.stringOrNull
            ?: error("cartoon_id not found in chapter memo")
        val timestamp = java.lang.System.currentTimeMillis() / 1000
        val sign = "cartoon_id${cartoonId}chapter_id${chapter.url}modesuppertimestamp$timestamp"
            .md5()
            .toHexString()
            .uppercase()
        val dto = client.get(
            "$BASE_URL/api/chapter/index?cartoon_id=$cartoonId" +
                "&chapter_id=${chapter.url}&mode=supper&timestamp=$timestamp&sign=$sign",
            Fetch.XHR,
        ).parseAs<ChapterPageDto>()
        return dto.data.list.mapIndexed { index, pageInfo ->
            Page(index, imageUrl = pageInfo.img)
        }
    }

    private suspend fun getList(
        page: Int,
        category: Int,
        pay: Int,
        end: Int,
        order: Int,
    ): MangasPage {
        val body = FormBody.Builder().apply {
            add("page", page.toString())
            add("pagesize", "20")
            add("cartoon_category_id", category.toString())
            add("is_pay", pay.toString())
            add("is_end", end.toString())
            add("order", order.toString())
        }.build()
        val dto = client.post(
            "$BASE_URL/api/cartoon/list",
            Fetch.XHR,
            body,
        ).parseAs<CartoonListDto>()
        val maxPage = dto.data.maxPage
        return MangasPage(
            dto.data.list.map { it.toSManga() },
            page < maxPage,
        )
    }

    private suspend fun getMangaDetails(manga: SManga): SManga {
        val doc = client.get(
            "$BASE_URL/comic/id/${manga.url}",
            Fetch.DOCUMENT,
        ).asJsoup()
        val cover = doc.selectFirst(".cover")?.attrOrNull("src") ?: ""
        val title = doc.title().takeIf { it.isNotEmpty() } ?: manga.title
        val authorText = doc.selectFirst(".writer")?.textOrNull()
        val descriptionText = doc.selectFirst(".matter")?.textOrNull()
        val genreText = doc.selectFirst(".tag")?.textOrNull()?.let { it.replace(" / ", ", ") }
        val statusText = doc.selectFirst(".solo")?.textOrNull()
        val status = if (statusText?.contains("已完结") == true) {
            SManga.COMPLETED
        } else {
            SManga.ONGOING
        }
        return manga.apply {
            this.title = title
            this.thumbnail_url = cover
            this.author = authorText ?: ""
            this.description = descriptionText
            this.genre = genreText ?: ""
            this.status = status
        }
    }

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val dto = client.get(
            "$BASE_URL/api/cartoon/dir?id=${manga.url}&order=desc",
            Fetch.XHR,
        ).parseAs<ChapterDirDto>()
        return dto.data.chapters.mapIndexed { index, chapter ->
            SChapter.create().apply {
                name = chapter.title
                url = chapter.chapterId
                date_upload = 0
                memo = buildJsonObject {
                    put("cartoon_id", manga.url)
                }
            }
        }
    }
}

private fun CartoonListDto.CartoonListData.Cartoon.toSManga(): SManga = SManga.create().apply {
    url = vid
    title = title
    thumbnail_url = pcVCover
}

private fun SearchDto.SearchData.SearchResult.toSManga(): SManga = SManga.create().apply {
    url = vid
    title = title
}
