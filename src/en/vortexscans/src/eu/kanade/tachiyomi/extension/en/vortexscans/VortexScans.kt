package eu.kanade.tachiyomi.extension.en.vortexscans

import eu.kanade.tachiyomi.multisrc.iken.Iken
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class VortexScans : Iken() {
    override val hideNovelsListedAsComics = true
    override val chapterPagesFromHtml = true

    // Read by apps that show comments, which look these two up by name and exchange JSON with them.
    @Suppress("unused")
    fun getCommentFeeds(): String = listOf(
        CommentFeed("comments", "Comments", listOf("manga", "chapter"), lazyReplies = true),
    ).toJsonString()

    @Suppress("unused")
    suspend fun getComments(request: String): String {
        val query = request.parseAs<CommentRequest>()

        if (query.parent != null) {
            val url = "$apiUrl/api/comments/${query.parent}/replies".toHttpUrl().newBuilder().apply {
                query.cursor?.let { addQueryParameter("cursor", it) }
            }.build()
            return client.get(url, Fetch.XHR).parseAs<RepliesDto>().toCommentPage().toJsonString()
        }

        val target = query.chapter ?: query.manga
        val url = "$apiUrl/api/comments/list".toHttpUrl().newBuilder().apply {
            addQueryParameter("targetType", if (query.chapter == null) "POST" else "CHAPTER")
            addQueryParameter("targetId", target.url.substringAfterLast("#"))
            addQueryParameter("sort", "recent")
            addQueryParameter("page", query.page.toString())
        }.build()

        return client.get(url, Fetch.XHR).parseAs<CommentsDto>().toCommentPage().toJsonString()
    }
}
