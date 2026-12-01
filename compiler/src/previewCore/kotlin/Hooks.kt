// The by-hand part of core's conversions (core/.../LibConversions.kt), reduced to what the fixture needs.
package keiyoushi.source.model

import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga

internal fun SManga.toLibByHand(lib: LibSManga) {
    lib.url = url
    lib.title = title
    lib.description = description
}

internal fun LibSManga.toCoreByHand(core: SManga) {
    core.url = url
    core.title = runCatching { title }.getOrDefault("")
    core.description = description
}

// A hand-written base (core/.../ModelExtras.kt): the generated SChapter extends it and leaves its members to it
abstract class SChapterExtras {
    var scanlator: String? = null
}

internal fun SChapter.toLibByHand(lib: LibSChapter) {
    lib.name = name
    lib.scanlator = scanlator
}

internal fun LibSChapter.toCoreByHand(core: SChapter) {
    core.name = name
    core.scanlator = scanlator
}

/** For the probe, which runs in another module: the conversions are internal to core. */
object Convert {
    fun manga(manga: SManga): LibSManga = manga.toLib()

    fun manga(manga: LibSManga): SManga = manga.toCore()

    fun chapter(chapter: SChapter): LibSChapter = chapter.toLib()

    fun chapter(chapter: LibSChapter): SChapter = chapter.toCore()

    fun page(page: Page): eu.kanade.tachiyomi.source.model.Page = page.toLib()

    fun update(manga: LibSManga, related: List<LibSManga>) = newSMangaUpdate(manga, emptyList(), related)
}
