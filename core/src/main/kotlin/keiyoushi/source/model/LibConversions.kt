package keiyoushi.source.model

import eu.kanade.tachiyomi.source.model.MangasPage as LibMangasPage
import eu.kanade.tachiyomi.source.model.Page as LibPage
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy as LibUpdateStrategy

/** The app's models leave url, title and name unset (lateinit) until a source sets them; an empty value here stays unset there. */
internal fun SManga.toLib(): LibSManga = LibSManga.create().also {
    if (url.isNotEmpty()) it.url = url
    if (title.isNotEmpty()) it.title = title
    it.thumbnail_url = thumbnailUrl
    it.artist = artist
    it.author = author
    it.status = status.toLib()
    it.description = description
    it.genre = genre
    it.update_strategy = updateStrategy.toLib()
    it.memo = memo
    it.initialized = initialized
}

internal fun LibSManga.toCore(): SManga = SManga().also {
    it.url = url
    it.title = title
    it.thumbnailUrl = thumbnail_url
    it.artist = artist
    it.author = author
    it.status = status.toCoreStatus()
    it.description = description
    it.genre = genre
    it.updateStrategy = update_strategy.toCore()
    it.memo = memo
    it.initialized = initialized
}

internal fun SChapter.toLib(): LibSChapter = LibSChapter.create().also {
    if (url.isNotEmpty()) it.url = url
    if (name.isNotEmpty()) it.name = name
    it.chapter_number = chapterNumber
    it.scanlator = scanlator
    it.date_upload = dateUpload
    it.memo = memo
}

internal fun LibSChapter.toCore(): SChapter = SChapter().also {
    it.url = url
    it.name = name
    it.chapterNumber = chapter_number
    it.scanlator = scanlator
    it.dateUpload = date_upload
    it.memo = memo
}

internal fun Page.toLib(): LibPage = LibPage(index, url, imageUrl, null)

internal fun LibPage.toCore(): Page = Page(index, url, imageUrl)

internal fun MangasPage.toLib(): LibMangasPage = LibMangasPage(mangas.map { it.toLib() }, hasNextPage)

internal fun LibMangasPage.toCore(): MangasPage = MangasPage(mangas.map { it.toCore() }, hasNextPage)

private fun UpdateStrategy.toLib(): LibUpdateStrategy = when (this) {
    UpdateStrategy.ALWAYS_UPDATE -> LibUpdateStrategy.ALWAYS_UPDATE
    UpdateStrategy.ONLY_FETCH_ONCE -> LibUpdateStrategy.ONLY_FETCH_ONCE
}

private fun LibUpdateStrategy.toCore(): UpdateStrategy = when (this) {
    LibUpdateStrategy.ALWAYS_UPDATE -> UpdateStrategy.ALWAYS_UPDATE
    LibUpdateStrategy.ONLY_FETCH_ONCE -> UpdateStrategy.ONLY_FETCH_ONCE
}

// The app's status values, as the lib's SManga constants define them
private fun SManga.Status.toLib(): Int = when (this) {
    SManga.Status.UNKNOWN -> 0
    SManga.Status.ONGOING -> 1
    SManga.Status.COMPLETED -> 2
    SManga.Status.LICENSED -> 3
    SManga.Status.PUBLISHING_FINISHED -> 4
    SManga.Status.CANCELLED -> 5
    SManga.Status.ON_HIATUS -> 6
}

private fun Int.toCoreStatus(): SManga.Status = when (this) {
    1 -> SManga.Status.ONGOING
    2 -> SManga.Status.COMPLETED
    3 -> SManga.Status.LICENSED
    4 -> SManga.Status.PUBLISHING_FINISHED
    5 -> SManga.Status.CANCELLED
    6 -> SManga.Status.ON_HIATUS
    else -> SManga.Status.UNKNOWN
}
