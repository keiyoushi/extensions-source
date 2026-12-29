package eu.kanade.tachiyomi.extension.vi.tusachxinhxinh

import eu.kanade.tachiyomi.multisrc.koi.Koi
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.ui.askPassword
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

@Source
abstract class TuSachXinhXinh : Koi() {

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        artist = document.selectFirst("strong:contains(Minh họa) + span")?.text()?.takeUnless(::isPlaceholder)
        rating = SManga.Rating.of(
            document.selectFirst("meta[itemprop=ratingValue]")?.attr("content")?.toDoubleOrNull(),
            max = 10,
            votes = document.selectFirst("meta[itemprop=reviewCount]")?.attr("content")?.toIntOrNull(),
        )
        stats = SManga.Stats(
            views = document.selectFirst("strong:contains(Tổng lượt xem) + span[title]")?.attr("title")?.toLongOrNull(),
        )
        originalLanguage = genres.firstNotNullOfOrNull(::comicTypeLanguage)
    }

    // The reader hides chapter images behind a login, but the WordPress REST API serves them unauthenticated
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val slug = chapterUrl.toHttpUrl().pathSegments.last(String::isNotEmpty)

        var content = fetchChapterContent(slug) ?: return emptyList()
        var message = "Chương này yêu cầu mật khẩu"
        // A wrong password answers with blank content, a right one with the images
        while (content.protected && content.rendered.isBlank()) {
            val password = askPassword(title = chapter.name, message = message, hint = "Mật khẩu") ?: return emptyList()
            content = fetchChapterContent(slug, password) ?: return emptyList()
            message = "Mật khẩu không chính xác"
        }

        return Jsoup.parseBodyFragment(content.rendered, chapterUrl)
            .select("img[src]")
            .mapIndexed { index, image -> Page(index, url = chapterUrl, imageUrl = image.absUrl("src")) }
    }

    private suspend fun fetchChapterContent(slug: String, password: String? = null): ChapterContent? {
        val url = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("slug", slug)
            .addQueryParameter("_fields", "content")
            .apply { if (password != null) addQueryParameter("password", password) }
            .build()

        return client.get(url, Fetch.XHR).parseAs<List<ChapterPost>>().firstOrNull()?.content
    }
}
