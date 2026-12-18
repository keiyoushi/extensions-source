package eu.kanade.tachiyomi.source.model

@Suppress("Unused")
class SMangaUpdate(
    val manga: suspend () -> SManga,
    val chapters: suspend () -> List<SChapter>,
    /**
     * Manga related to this one, fetched only when the app asks. `null` when the source doesn't provide related
     * manga.
     *
     * @since tachiyomix 1.7
     */
    val related: (suspend () -> List<SManga>)? = null,
) {
    constructor(
        manga: SManga,
        chapters: List<SChapter>,
        related: List<SManga>? = null,
    ) : this({ manga }, { chapters }, related?.let { list -> suspend { list } })

    constructor(
        manga: SManga,
        chapters: suspend () -> List<SChapter>,
        related: (suspend () -> List<SManga>)? = null,
    ) : this({ manga }, chapters, related)

    /** The only constructor apps without tachiyomix 1.7 have. */
    constructor(manga: SManga, chapters: List<SChapter>) : this({ manga }, { chapters })

    @Deprecated("Use the suspend API instead", level = DeprecationLevel.HIDDEN)
    @JvmName("getManga")
    fun getMangaLegacy(): SManga = throw Exception("Stub!")

    @Deprecated("Use the suspend API instead", level = DeprecationLevel.HIDDEN)
    @JvmName("getChapters")
    fun getChaptersLegacy(): List<SChapter> = throw Exception("Stub!")
}
