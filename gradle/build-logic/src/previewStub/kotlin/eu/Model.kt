@file:Suppress("unused")

package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.annotations.PreviewApi

interface SManga {
    var title: String

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var altTitles: List<String>

    @get:PreviewApi("t", absent = "SAFE")
    @set:PreviewApi("t")
    var contentRating: ContentRating

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var rating: Rating?

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var links: List<Link>

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var language: String

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var locked: Boolean

    /** Non-null sealed getter: its absent value names an object case. */
    @get:PreviewApi("t", absent = "Open")
    @set:PreviewApi("t")
    var access: Access

    @PreviewApi("t")
    enum class ContentRating { SAFE, SUGGESTIVE, ADULT }

    /** Sealed with data objects and a data class holding a stdlib type, passed by reference. */
    @PreviewApi("t")
    sealed interface Access {
        data object Open : Access
        data object Locked : Access
        data class Scheduled(val unlockAt: kotlin.time.Instant) : Access
    }

    @PreviewApi("t")
    data class Rating(val value: Double, val max: Int, val votes: Int? = null)

    @PreviewApi("t")
    data class Link(val label: String, val url: String, val tags: Map<String, ContentRating> = emptyMap())

    companion object {
        fun create(): SManga = SMangaImpl()
    }
}

class SMangaImpl : SManga {
    override var title = ""
    override var altTitles: List<String> = emptyList()
    override var contentRating = SManga.ContentRating.SAFE
    override var rating: SManga.Rating? = null
    override var links: List<SManga.Link> = emptyList()
    override var language = "app"
    override var locked = false
    override var access: SManga.Access = SManga.Access.Open
}

/** A plain (non-data) value class, like ThumbnailInfo. */
@PreviewApi("t")
class Thumb(val url: String?, val ratio: Double = 1.0)

class SMangaUpdate(val manga: SManga, val chapters: List<String>) {
    @get:PreviewApi("t")
    var related: List<SManga>? = null
        private set

    @PreviewApi("t")
    constructor(manga: SManga, chapters: List<String>, related: List<SManga>) : this(manga, chapters) {
        this.related = related
    }
}
