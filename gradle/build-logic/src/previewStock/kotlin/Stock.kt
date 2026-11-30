// A fake stock app: the same app classes without any preview member or type.
@file:Suppress("unused")

package eu.kanade.tachiyomi.source.model

interface SManga {
    var title: String

    companion object {
        fun create(): SManga = SMangaImpl()
    }
}

class SMangaImpl : SManga {
    override var title = ""
}

class SMangaUpdate(val manga: SManga, val chapters: List<String>)
