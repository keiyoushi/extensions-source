package keiyoushi.source.model

/**
 * Updated details and chapters of a manga, returned by [keiyoushi.source.KeiSource.getMangaUpdate].
 *
 * Mirrors the callback-based `SMangaUpdate` of extensions-lib 1.7. Apps with tachiyomix 1.7 run [manga] and
 * [chapters] themselves, only the ones they need; on older apps [keiyoushi.source.KeiSource] runs both concurrently.
 *
 * @property manga Returns the manga's details, marked [SManga.initialized] so the app doesn't fetch them again.
 * @property chapters Returns the manga's chapters.
 */
class SMangaUpdate(
    manga: suspend () -> SManga,
    val chapters: suspend () -> List<SChapter>,
) {
    val manga: suspend () -> SManga = { manga().apply { initialized = true } }

    constructor(manga: SManga, chapters: List<SChapter>) : this({ manga }, { chapters })
    constructor(manga: SManga, chapters: suspend () -> List<SChapter>) : this({ manga }, chapters)
}
