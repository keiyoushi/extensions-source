@file:Suppress("unused", "PropertyName")

package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.annotations.PreviewApi

interface SManga {
    var url: String
    var title: String
    var description: String?
    var genre: String?
    var status: Int

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var altTitles: List<String>

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var language: String?

    @get:PreviewApi("t", absent = "Safe")
    @set:PreviewApi("t")
    var sexualContent: SexualContent

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var rating: Rating?

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var externalLinks: List<ExternalLink>

    @PreviewApi("t")
    enum class SexualContent {
        Safe,
        Suggestive,
        Erotic, // not in previewOlder
    }

    @PreviewApi("t")
    data class Rating(val score: Int, val votes: Int? = null)

    @PreviewApi("t")
    data class ExternalLink(val label: String, val url: String, val language: String? = null)

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1

        @PreviewApi("t")
        const val DROPPED = 7

        fun create(): SManga = SMangaImpl()
    }
}

class SMangaImpl : SManga {
    override var url = ""
    override lateinit var title: String
    override var description: String? = null
    override var genre: String? = null
    override var status = 0
    override var altTitles = emptyList<String>()
    override var language: String? = null
    override var sexualContent = SManga.SexualContent.Safe
    override var rating: SManga.Rating? = null
    override var externalLinks = emptyList<SManga.ExternalLink>()
}

interface SChapter {
    var url: String
    var name: String
    var chapter_number: Float
    var scanlator: String?

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var language: String?

    @get:PreviewApi("t", absent = "Open")
    @set:PreviewApi("t")
    var contentAccess: ContentAccess

    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var thumbnail: Thumbnail?

    @PreviewApi("t")
    sealed interface ContentAccess {
        @PreviewApi("t")
        data object Open : ContentAccess

        @PreviewApi("t")
        data object Locked : ContentAccess

        @PreviewApi("t") // not in previewOlder
        data class Scheduled(val unlockAt: Long) : ContentAccess // not in previewOlder
    }

    @PreviewApi("t")
    data class Thumbnail(val url: String, val aspectRatio: Double = 1.0)

    companion object {
        fun create(): SChapter = SChapterImpl()
    }
}

class SChapterImpl : SChapter {
    override var url = ""
    override var name = ""
    override var chapter_number = -1f
    override var scanlator: String? = null
    override var language: String? = null
    override var contentAccess: SChapter.ContentAccess = SChapter.ContentAccess.Open
    override var thumbnail: SChapter.Thumbnail? = null
}

class Page(val index: Int, val url: String = "", var imageUrl: String? = null, var uri: Any? = null) {
    @get:PreviewApi("t")
    @set:PreviewApi("t")
    var backgroundMusicUrl: String? = null
}

class SMangaUpdate(val manga: SManga, val chapters: List<SChapter>) {
    private var relatedList: List<SManga>? = null

    @PreviewApi("t")
    constructor(manga: SManga, chapters: List<SChapter>, related: List<SManga>?) : this(manga, chapters) {
        relatedList = related
    }

    @get:PreviewApi("t")
    val related: (suspend () -> List<SManga>)?
        get() = relatedList?.let { { it } }
}
