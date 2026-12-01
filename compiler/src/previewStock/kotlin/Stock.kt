// A fake stock app: previewLib's app classes without any preview member or type.
@file:Suppress("unused", "PropertyName")

package eu.kanade.tachiyomi.source.model

interface SManga {
    var url: String
    var title: String
    var description: String?
    var genre: String?
    var status: Int

    companion object {
        fun create(): SManga = SMangaImpl()
    }
}

class SMangaImpl : SManga {
    override var url = ""
    override lateinit var title: String
    override var description: String? = null
    override var genre: String? = null
    override var status = 0
}

interface SChapter {
    var url: String
    var name: String
    var chapter_number: Float
    var scanlator: String?

    companion object {
        fun create(): SChapter = SChapterImpl()
    }
}

class SChapterImpl : SChapter {
    override var url = ""
    override var name = ""
    override var chapter_number = -1f
    override var scanlator: String? = null
}

class Page(val index: Int, val url: String = "", var imageUrl: String? = null, var uri: Any? = null)

class SMangaUpdate(val manga: SManga, val chapters: List<SChapter>)
