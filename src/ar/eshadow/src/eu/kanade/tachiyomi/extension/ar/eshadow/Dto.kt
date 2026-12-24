package eu.kanade.tachiyomi.extension.ar.eshadow

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class MangaList(
    private val items: List<Manga>,
) {
    fun toMangasPage(baseUrl: String) = MangasPage(items.map { it.toSManga(baseUrl) }, false)
}

@Serializable
class MangaDetails(
    val manga: Manga,
)

@Serializable
class Manga(
    private val id: String,
    private val slug: String,
    private val title: String,
    private val description: String? = null,
    private val cover: String? = null,
    private val author: String? = null,
    private val status: String? = null,
    private val chapters: List<Chapter> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = id
        title = this@Manga.title
        thumbnailUrl = cover?.let {
            "$baseUrl/api/img".toHttpUrl().newBuilder()
                .addQueryParameter("src", it)
                .addQueryParameter("w", "560")
                .addQueryParameter("q", "80")
                .toString()
        }
        description = this@Manga.description
        author = this@Manga.author
        status = when (this@Manga.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        memo = buildJsonObject {
            put("slug", slug)
        }
    }

    fun toSChapterList() = chapters.map { it.toSChapter(slug) }
}

@Serializable
class ChapterDetails(
    val chapter: Chapter,
)

@Serializable
class Chapter(
    private val id: String,
    private val slug: String,
    private val number: Float,
    private val title: String? = null,
    private val publishedAt: String? = null,
    val pages: List<String> = emptyList(),
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val label = this@Chapter.number.toString().removeSuffix(".0")

        url = id
        name = "الفصل $label" + title?.takeIf { it != "Chapter $label" }?.let { " - $it" }.orEmpty()
        chapterNumber = this@Chapter.number
        dateUpload = Instant.tryParse(publishedAt)
        memo = buildJsonObject {
            put("slug", "$mangaSlug/$slug")
        }
    }
}
