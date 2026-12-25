package eu.kanade.tachiyomi.extension.ja.wanpanman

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.Normalizer
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Wanpanman : KeiSource() {

    override val supportsLatest = false

    // The site has a single work
    private fun createManga() = SManga(
        url = "/",
        title = "ワンパンマン",
        thumbnailUrl = "$baseUrl/top.jpg",
        author = "ONE",
        status = SManga.Status.ONGOING,
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = MangasPage(listOf(createManga()).filter { it.title.contains(query.trim()) }, false)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = createManga().takeIf { url.host == baseUrl.toHttpUrl().host }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(createManga()) { if (fetchChapters) getChapterList(manga) else chapters }

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val dates = UPDATE.findAll(document.text().toHalfWidth()).associate { it.groupValues[2].toDouble() to it.groupValues[1] }
        return document.select("a[href*=fc2-imageviewer]").map { link ->
            val viewer = link.absUrl("href").toHttpUrl()
            val number = link.text().toHalfWidth().removeSurrounding("第", "話").toDoubleOrNull()
            SChapter(
                url = "${viewer.queryParameter("aid")}/${viewer.queryParameter("iid")}",
                name = link.text(),
                number = number,
                dateUpload = dateFormat.tryParseDate(dates[number], JAPAN),
            )
        }.asReversed()
    }

    // Chapters are numbered in full-width digits, which the app can't read
    private fun String.toHalfWidth() = Normalizer.normalize(this, Normalizer.Form.NFKC)

    override fun getChapterUrl(chapter: SChapter): String {
        val (aid, iid) = chapter.url.split('/')
        return "$baseUrl/fc2-imageviewer/?aid=$aid&iid=$iid"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val folder = "$baseUrl/fc2-imageviewer/${chapter.url}"
        return client.get("$folder/metadata.json", Fetch.XHR).parseAs<ImageSet>().imageItemList
            .mapIndexed { index, image -> Page(index, imageUrl = "$folder/${image.fileName}") }
    }

    companion object {
        // 2026年7月11日 160話更新
        private val UPDATE = Regex("""(\d{4}年\d{1,2}月\d{1,2}日)\s*([\d.]+)話更新""")
        private val JAPAN = ZoneId.of("Asia/Tokyo")
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.ROOT)
    }
}
