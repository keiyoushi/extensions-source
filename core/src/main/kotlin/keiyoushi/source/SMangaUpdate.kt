package keiyoushi.source

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga

/**
 * Updated details and chapters of a manga, returned by [KeiSource.fetchMangaUpdate].
 *
 * Mirrors the callback-based `SMangaUpdate` of extensions-lib 1.7. [KeiSource] runs [manga], [chapters] and
 * [related] concurrently.
 *
 * @property manga Returns the manga's details.
 * @property chapters Returns the manga's chapters.
 * @property related Returns manga related to the manga, or `null` if the source doesn't provide related manga. An
 *   empty list means the source found none. Run only for an app that takes them.
 */
class SMangaUpdate(
    val manga: suspend () -> SManga,
    val chapters: suspend () -> List<SChapter>,
    val related: (suspend () -> List<SManga>)? = null,
) {
    constructor(manga: SManga, chapters: List<SChapter>) : this({ manga }, { chapters })
    constructor(manga: SManga, chapters: suspend () -> List<SChapter>) : this({ manga }, chapters)
}
