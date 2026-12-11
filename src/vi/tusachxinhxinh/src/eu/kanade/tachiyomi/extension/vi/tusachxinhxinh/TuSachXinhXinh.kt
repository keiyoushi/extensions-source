package eu.kanade.tachiyomi.extension.vi.tusachxinhxinh

import eu.kanade.tachiyomi.multisrc.koi.Koi
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.utils.parseAs
import keiyoushi.utils.ui.askPassword
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

@Source
abstract class TuSachXinhXinh : Koi() {

    // The reader hides chapter images behind a login, but the WordPress REST API serves them unauthenticated
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val slug = chapterUrl.toHttpUrl().pathSegments.last(String::isNotEmpty)

        var post = fetchChapterPost(slug) ?: throw Exception("Không tìm thấy chương")
        if (post.content.protected) {
            val password = askPassword(title = chapter.name, message = "Chương này yêu cầu mật khẩu", hint = "Mật khẩu")
                ?: throw Exception("Đã hủy nhập mật khẩu")
            // A wrong password answers with blank content, a right one with the images
            post = fetchChapterPost(slug, password)?.takeUnless { it.content.rendered.isBlank() }
                ?: throw Exception("Mật khẩu không chính xác")
        }

        // REST content keeps each upload's original, now stale, host; the live domain serves every upload
        val baseHttpUrl = baseUrl.toHttpUrl()
        return Jsoup.parseBodyFragment(post.content.rendered, chapterUrl)
            .select("img")
            .mapNotNull { element ->
                val src = element.absUrl("src").toHttpUrlOrNull() ?: return@mapNotNull null
                src.newBuilder().scheme(baseHttpUrl.scheme).host(baseHttpUrl.host).build().toString()
            }
            .mapIndexed { index, imageUrl -> Page(index, url = chapterUrl, imageUrl = imageUrl) }
    }

    private suspend fun fetchChapterPost(slug: String, password: String? = null): ChapterPost? {
        val url = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("slug", slug)
            .addQueryParameter("_fields", "content")
            .apply { if (password != null) addQueryParameter("password", password) }
            .build()

        return client.get(url, Fetch.XHR).parseAs<List<ChapterPost>>().firstOrNull()
    }
}
