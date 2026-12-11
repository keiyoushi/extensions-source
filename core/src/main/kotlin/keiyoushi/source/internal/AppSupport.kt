package keiyoushi.source.internal

import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter

/**
 * Which tachiyomix 1.7 members the app has. Apps adopt them one at a time, and using one the app lacks throws
 * NoSuchMethodError. Vars so tests can switch them.
 */
internal object AppSupport {
    var chapterThumbnail = LibSChapter::class.java.has("getThumbnail")

    // runCatching catches Throwable: a getter whose return type the app lacks throws NoClassDefFoundError
    private fun Class<*>.has(getter: String) = runCatching { getMethod(getter) }.isSuccess
}
