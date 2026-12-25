package eu.kanade.tachiyomi.extension.en.bunmanga

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.utils.asJsoup
import okhttp3.FormBody
import org.jsoup.nodes.Document

private val LOCK_SUM_REGEX = Regex("""(\d+)\s*\+\s*(\d+)""")

@Source
abstract class BunManga : MadaraNoAjax() {
    override fun hasNextPage(document: Document, page: Int) = hasNextPageByTotal(document, page)

    // Newest chapters sit behind a 403 password page that prints its own answer; unlocking sets a site-wide cookie
    override suspend fun fetchChapterDocument(chapterUrl: String): Document {
        val response = client.get(chapterUrl, Fetch.DOCUMENT, ensureSuccess = false)
        val code = response.code
        val document = response.asJsoup()
        val form = document.selectFirst(".mhcl-lock-box form")
        val sum = document.selectFirst(".mhcl-lock-description")?.text()?.let(LOCK_SUM_REGEX::find)?.destructured
        if (form == null || sum == null) {
            if (code !in 200..299) throw HttpException(code)
            return document
        }
        val (a, b) = sum
        val body = FormBody.Builder().apply {
            form.select("input[type=hidden]").forEach { add(it.attr("name"), it.attr("value")) }
            add("mhcl_password", (a.toInt() + b.toInt()).toString())
        }.build()
        return client.post(chapterUrl, Fetch.DOCUMENT.from(chapterUrl), body).asJsoup()
    }
}
