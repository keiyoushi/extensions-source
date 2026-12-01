package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.annotations.PreviewApi

/**
 * A manga's details and chapters, from [eu.kanade.tachiyomi.source.Source.getMangaUpdate].
 *
 * The callback constructors and getters are tachiyomix 1.7: an app without them has only
 * `SMangaUpdate(manga, chapters)` with values, and no fallback from a callback is possible, so build updates with that
 * one where an app may lack them.
 */
@Suppress("Unused")
class SMangaUpdate
@PreviewApi(since = "1.7.0-pr1")
constructor(
    @get:PreviewApi(since = "1.7.0-pr1")
    val manga: suspend () -> SManga,
    @get:PreviewApi(since = "1.7.0-pr1")
    val chapters: suspend () -> List<SChapter>,
) {
    constructor(manga: SManga, chapters: List<SChapter>) : this({ manga }, { chapters })

    @PreviewApi(since = "1.7.0-pr1")
    constructor(manga: SManga, chapters: suspend () -> List<SChapter>) : this({ manga }, chapters)

    /**
     * An update that also carries manga related to [manga].
     *
     * On an app without it, this falls back to the constructor matching the leading parameters,
     * `SMangaUpdate(manga, chapters)`, and [related] is dropped.
     *
     * @param related manga related to [manga], or `null` if the source doesn't provide related manga. An empty list
     * means the source found none.
     */
    @PreviewApi(since = "tachiyomix#37")
    constructor(manga: SManga, chapters: List<SChapter>, related: List<SManga>?) : this({ manga }, { chapters })

    /**
     * Returns manga related to [manga], fetched only when the app asks for them. `null` if the source doesn't
     * provide related manga; an empty list means it found none.
     *
     * On an app without it, reading it gives `null`.
     */
    @get:PreviewApi(since = "tachiyomix#37")
    val related: (suspend () -> List<SManga>)?
        get() = throw Exception("Stub!")

    @Deprecated("Use the suspend API instead", level = DeprecationLevel.HIDDEN)
    @JvmName("getManga")
    fun getMangaLegacy(): SManga = throw Exception("Stub!")

    @Deprecated("Use the suspend API instead", level = DeprecationLevel.HIDDEN)
    @JvmName("getChapters")
    fun getChaptersLegacy(): List<SChapter> = throw Exception("Stub!")
}
