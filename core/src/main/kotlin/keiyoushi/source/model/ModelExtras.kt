package keiyoushi.source.model

// Hand-written bases of the generated SManga and SChapter (compiler/.../ModelProcessor.kt skips the members declared
// here): the app's legacy members as deprecated aliases, kept for our own sources until they move to the 1.7 member,
// and core-only members. An alias reads what the source wrote, else what the app sent; only what the source wrote is
// sent back (LibConversions.kt).

abstract class SMangaExtras {
    /** The app's legacy genre text; left unwritten, the app's comes from [SManga.genres]. */
    @Deprecated("Set genres; this sets the app's legacy genre text")
    var genre: String?
        get() = if (genreWritten) sourceGenre else appGenre
        set(value) {
            sourceGenre = value
            genreWritten = true
        }

    /**
     * Members `fallbackDescription` doesn't print for apps without them, by name (`"altTitles"`), e.g. what a source
     * setting keeps out of the description. Core-only.
     */
    var fallbackLeavesOut: Set<String> = emptySet()

    // The rating on the site's own scale, to print it that way on apps without SManga.rating
    internal var siteRating: SiteRating? = null

    internal var genreWritten = false
    internal var sourceGenre: String? = null

    // What the app sent, on a manga from the app; null on one the source made
    internal var appGenre: String? = null
    internal var appGenres: List<String>? = null
}

abstract class SChapterExtras {
    /** The app's legacy chapter number; left unwritten, the app's comes from [SChapter.number]. */
    @Deprecated("Set number; this sets the app's legacy chapter_number")
    var chapter_number: Float
        get() = sourceChapterNumber ?: appChapterNumber ?: -1f
        set(value) {
            sourceChapterNumber = value
        }

    /** The app's legacy scanlator text; left unwritten, the app's comes from [SChapter.scanlators]. */
    @Deprecated("Set scanlators; this sets the app's legacy scanlator text")
    var scanlator: String?
        get() = if (scanlatorWritten) sourceScanlator else appScanlator
        set(value) {
            sourceScanlator = value
            scanlatorWritten = true
        }

    internal var sourceChapterNumber: Float? = null
    internal var scanlatorWritten = false
    internal var sourceScanlator: String? = null

    // What the app sent, on a chapter from the app; null on one the source made
    internal var appChapterNumber: Float? = null
    internal var appScanlator: String? = null
    internal var appNumber: String? = null
    internal var appScanlators: List<String>? = null
}

/** A rating on the site's own scale: [value] out of [max], from [votes] votes. */
internal class SiteRating(val value: Double, val max: Int, val votes: Int?)
