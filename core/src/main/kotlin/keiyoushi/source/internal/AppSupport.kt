package keiyoushi.source.internal

import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga

/**
 * Which tachiyomix 1.7 members the app has. Apps adopt them one at a time, and using one the app lacks throws
 * NoSuchMethodError. Vars so tests can switch them.
 */
internal object AppSupport {
    var chapterThumbnail = LibSChapter::class.java.has("getThumbnail")

    // Setters: pre-1.7 Mihon's SManga has a getGenres() helper of its own
    var genres = LibSManga::class.java.has("setGenres", List::class.java)
    var scanlators = LibSChapter::class.java.has("setScanlators", List::class.java)

    // runCatching catches Throwable: a member whose types the app lacks throws NoClassDefFoundError
    private fun Class<*>.has(method: String, vararg params: Class<*>) = runCatching { getMethod(method, *params) }.isSuccess
}
