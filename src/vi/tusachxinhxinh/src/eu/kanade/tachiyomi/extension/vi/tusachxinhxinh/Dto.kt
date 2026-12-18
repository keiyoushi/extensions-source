package eu.kanade.tachiyomi.extension.vi.tusachxinhxinh

import kotlinx.serialization.Serializable

@Serializable
class ChapterPost(val content: ChapterContent)

@Serializable
class ChapterContent(val rendered: String, val protected: Boolean)
