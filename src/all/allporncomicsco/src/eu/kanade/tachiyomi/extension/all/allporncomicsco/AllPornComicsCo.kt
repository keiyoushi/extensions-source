package eu.kanade.tachiyomi.extension.all.allporncomicsco

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class AllPornComicsCo : MadaraNoAjax() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    override val chapterMode = ChapterMode.MangaAjax
    override val archiveUrlSelector = "h3 > a:not([target=_self]):last-of-type"
    override val genreDirectory = "comic-genre"
    override val filterGenresSelector = "ul.second-menu"
    override fun processThumbnail(url: String?, fromSearch: Boolean): String? = url?.withoutWordPressSize()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = super.getMangaUpdate(
        manga.apply {
            val path = memoPath(this) ?: url.takeIf { !it.all(Char::isDigit) }
            path?.let { memo = JsonObject(memo + ("path" to JsonPrimitive(it.fromComic()))) }
        },
        chapters,
        fetchDetails,
        fetchChapters,
    )

    override suspend fun getMangaByUrl(url: HttpUrl) = super.getMangaByUrl(url.newBuilder().encodedPath(url.encodedPath.fromComic()).build())

    override fun getMangaUrl(manga: SManga) = super.getMangaUrl(manga).fromComic()

    override fun getChapterUrl(chapter: SChapter) = super.getChapterUrl(chapter).fromComic()

    // Series and chapters stored before the move from /comic/ to /manga/
    private fun String.fromComic() = replaceFirst(COMIC_PATH_REGEX, "$1/manga/")

    companion object {
        private val COMIC_PATH_REGEX = Regex("""^(https://[^/]+)?/comic/""")
    }
}
