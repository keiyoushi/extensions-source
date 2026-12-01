package tachiyomix.source

import eu.kanade.tachiyomi.annotations.PreviewApi

@PreviewApi("t")
interface Migration {
    val version: Int
}
