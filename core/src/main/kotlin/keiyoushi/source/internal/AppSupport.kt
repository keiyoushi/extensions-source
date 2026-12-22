package keiyoushi.source.internal

import eu.kanade.tachiyomi.source.model.Page as LibPage
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate as LibSMangaUpdate

/**
 * Which tachiyomix 1.7 members the app has. Apps adopt them one at a time, and using one the app lacks throws
 * NoSuchMethodError. Vars so tests can switch them.
 */
internal object AppSupport {
    var chapterThumbnail = LibSChapter::class.java.has("getThumbnail")
    var chapterNumber = LibSChapter::class.java.has("getNumber")
    var chapterVolume = LibSChapter::class.java.has("getVolume")
    var chapterLanguage = LibSChapter::class.java.has("getLanguage")
    var contentAccess = LibSChapter::class.java.has("getContentAccess")
    var chapterNote = LibSChapter::class.java.has("getNote")
    var chapterStats = LibSChapter::class.java.has("getStats")
    var chapterMusic = LibSChapter::class.java.has("getHasMusic")
    var pageMusic = LibPage::class.java.has("getMusicKey")
    var altTitles = LibSManga::class.java.has("getAltTitles")
    var readingMode = LibSManga::class.java.has("getReadingMode")
    var banner = LibSManga::class.java.has("getBanner")
    var trackers = LibSManga::class.java.has("getTrackers")
    var contentRating = LibSManga::class.java.has("getContentRating")
    var rating = LibSManga::class.java.has("getRating")
    var stats = LibSManga::class.java.has("getStats")
    var externalLinks = LibSManga::class.java.has("getExternalLinks")
    var extraInfo = LibSManga::class.java.has("getExtraInfo")
    var language = LibSManga::class.java.has("getLanguage")
    var originalLanguage = LibSManga::class.java.has("getOriginalLanguage")
    var droppedUpcoming = runCatching { LibSManga::class.java.getField("DROPPED") }.isSuccess

    // Setters: pre-1.7 Mihon's SManga has a getGenres() helper of its own
    var genres = LibSManga::class.java.has("setGenres", List::class.java)
    var scanlators = LibSChapter::class.java.has("setScanlators", List::class.java)

    // The (manga, chapters, related) callback constructor; suspend lambdas are Function1 on the JVM
    var callbackUpdate = runCatching {
        LibSMangaUpdate::class.java.getConstructor(Function1::class.java, Function1::class.java, Function1::class.java)
    }.isSuccess

    // runCatching catches Throwable: a member whose types the app lacks throws NoClassDefFoundError
    private fun Class<*>.has(method: String, vararg params: Class<*>) = runCatching { getMethod(method, *params) }.isSuccess
}
