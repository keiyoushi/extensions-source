@file:Suppress("DEPRECATION")

package keiyoushi.source.model

import keiyoushi.source.internal.AppSupport
import keiyoushi.utils.MarkdownDescription
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.truncate
import eu.kanade.tachiyomi.source.model.MangasPage as LibMangasPage
import eu.kanade.tachiyomi.source.model.Page as LibPage
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy as LibUpdateStrategy

internal fun SManga.toLib(): LibSManga = LibSManga.create().also {
    it.url = url
    it.title = title
    if (AppSupport.altTitles) it.altTitles = libAltTitles()
    it.thumbnail_url = thumbnailUrl
    if (AppSupport.banner) it.banner = banner
    it.artist = artist
    it.author = author
    it.status = status.toLib()
    if (AppSupport.language) it.language = language
    if (AppSupport.originalLanguage) it.originalLanguage = originalLanguage
    if (AppSupport.contentRating) it.contentRating = contentRating?.toLib()
    if (AppSupport.rating) it.rating = rating?.let { rating -> LibSManga.Rating(rating.score, rating.votes) }
    it.description = libDescription()
    if (AppSupport.genres) {
        it.genres = genres
    } else {
        it.genre = genres.joinToString().ifEmpty { null }
    }
    if (AppSupport.externalLinks) {
        it.externalLinks = libExternalLinks().map { link -> LibSManga.ExternalLink(link.label, link.url!!, link.language) }
    }
    if (AppSupport.extraInfo) it.extraInfo = libExtraInfo().map { info -> LibSManga.ExtraInfo(info.label, info.value!!) }
    if (AppSupport.trackers) it.trackers = trackers.toLib()
    if (AppSupport.stats) it.stats = LibSManga.Stats(stats.views, stats.likes, stats.followers)
    if (AppSupport.readingMode) it.readingMode = readingMode?.toLib()
    it.update_strategy = updateStrategy.toLib()
    it.memo = memo
    it.initialized = initialized
}

internal fun LibSManga.toCore(): SManga = SManga(
    url = url,
    title = title,
    altTitles = if (AppSupport.altTitles) altTitles else emptyList(),
    thumbnailUrl = thumbnail_url,
    banner = if (AppSupport.banner) banner else null,
    artist = artist,
    author = author,
    status = status.toCoreStatus(),
    language = if (AppSupport.language) language else null,
    originalLanguage = if (AppSupport.originalLanguage) originalLanguage else null,
    contentRating = if (AppSupport.contentRating) contentRating?.toCore() else null,
    rating = if (AppSupport.rating) rating?.let { SManga.Rating(it.score, it.votes) } else null,
    description = description,
    genres = if (AppSupport.genres) genres else genre.splitList(),
    externalLinks = if (AppSupport.externalLinks) externalLinks.map { SManga.ExternalLink(it.label, it.url, it.language) } else emptyList(),
    extraInfo = if (AppSupport.extraInfo) extraInfo.map { SManga.ExtraInfo(it.label, it.value) } else emptyList(),
    trackers = if (AppSupport.trackers) trackers.toCore() else SManga.Trackers(),
    stats = if (AppSupport.stats) SManga.Stats(stats.views, stats.likes, stats.followers) else SManga.Stats(),
    readingMode = if (AppSupport.readingMode) readingMode?.toCore() else null,
    updateStrategy = update_strategy.toCore(),
    memo = memo,
    initialized = initialized,
)

private fun SManga.libAltTitles(): List<String> = altTitles.map { it.trim() }
    .filter { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }
    .distinct()

private fun SManga.libExternalLinks(): List<SManga.ExternalLink> = externalLinks.mapNotNull { link ->
    link.url?.trim()?.takeIf { it.isNotEmpty() }?.let { SManga.ExternalLink(link.label.trim(), it, link.language) }
}

private fun SManga.libExtraInfo(): List<SManga.ExtraInfo> = extraInfo.mapNotNull { info ->
    val label = info.label.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
    info.value?.trim()?.takeIf { it.isNotEmpty() }?.let { SManga.ExtraInfo(label, it) }
}

/**
 * The description the app gets: members the app lacks are added to it as text, the way sources wrote them before
 * tachiyomix 1.7, so moving a source onto them hides nothing in older apps.
 */
internal fun SManga.libDescription(): String? {
    val rating = rating.takeUnless { AppSupport.rating }
    val stats = if (AppSupport.stats) emptyList() else stats.legacyText()
    val altTitles = if (AppSupport.altTitles) emptyList() else libAltTitles()
    val externalLinks = if (AppSupport.externalLinks) emptyList() else libExternalLinks()
    val extraInfo = if (AppSupport.extraInfo) emptyList() else libExtraInfo()
    if (rating == null && stats.isEmpty() && altTitles.isEmpty() && externalLinks.isEmpty() && extraInfo.isEmpty()) {
        return description
    }
    return MarkdownDescription.Builder()
        .rating(rating?.let { it.score / 10.0 }, votes = rating?.votes)
        .info(*stats.toTypedArray())
        .markdown(description)
        .apply { extraInfo.forEach { field(it.label, it.value) } }
        .altTitles(altTitles)
        .links(externalLinks.map { it.label to it.url })
        .build()
}

// Symbols rather than words, which would need a language
private fun SManga.Stats.legacyText(): List<String> {
    val format = NumberFormat.getIntegerInstance(Locale.getDefault())
    return listOfNotNull(
        views?.let { "👁 ${format.format(it)}" },
        likes?.let { "♥ ${format.format(it)}" },
        followers?.let { "🔖 ${format.format(it)}" },
    )
}

internal fun SChapter.toLib(): LibSChapter = LibSChapter.create().also {
    it.url = url
    val locked = contentAccess is SChapter.ContentAccess.Locked || contentAccess is SChapter.ContentAccess.Scheduled
    it.name = (if (locked && !AppSupport.contentAccess) "🔒 " else "") + name + (if (hasMusic && !AppSupport.chapterMusic) " ♫" else "")
    // Still the only number apps without tachiyomix 1.7 have, and the one they order by
    it.chapter_number = chapterNumber
    if (AppSupport.chapterNumber) it.number = number?.toLibNumber()
    if (AppSupport.chapterVolume) it.volume = volume?.toString()
    if (AppSupport.scanlators) {
        it.scanlators = scanlators
    } else {
        it.scanlator = scanlators.joinToString().ifEmpty { null }
    }
    it.date_upload = dateUpload
    it.memo = memo
    if (AppSupport.chapterLanguage) it.language = language
    if (AppSupport.chapterThumbnail) it.thumbnail = thumbnail?.toLib()
    if (AppSupport.contentAccess) it.contentAccess = contentAccess.toLib()
    if (AppSupport.chapterNote) it.note = note
    if (AppSupport.chapterStats) it.stats = LibSChapter.Stats(stats.views, stats.likes)
    if (AppSupport.chapterMusic) it.hasMusic = hasMusic
}

internal fun LibSChapter.toCore(): SChapter = SChapter(
    url = url,
    name = name,
    volume = if (AppSupport.chapterVolume) volume?.toCoreVolume() else null,
    number = if (AppSupport.chapterNumber) number?.toCoreNumber() else chapter_number.toCoreNumber(),
    scanlators = if (AppSupport.scanlators) scanlators else scanlator.splitList(),
    dateUpload = date_upload,
    language = if (AppSupport.chapterLanguage) language else null,
    thumbnail = if (AppSupport.chapterThumbnail) thumbnail?.toCore() else null,
    contentAccess = if (AppSupport.contentAccess) contentAccess.toCore() else SChapter.ContentAccess.Open,
    note = if (AppSupport.chapterNote) note else null,
    stats = if (AppSupport.chapterStats) SChapter.Stats(stats.views, stats.likes) else SChapter.Stats(),
    memo = memo,
    hasMusic = AppSupport.chapterMusic && hasMusic,
)

/** The lib's chapter number format: a whole number without a decimal part, `"nan"` for an unknown one. */
internal fun Double.toLibNumber(): String = when {
    !isFinite() -> "nan"
    this == truncate(this) && absoluteValue < 1e15 -> toLong().toString()
    else -> toString()
}

// A trailing letter ("1a") has no place in a Double; "nan" and anything unreadable stay unknown
internal fun String.toCoreNumber(): Double = trimEnd { it.isLetter() }.toDoubleOrNull() ?: Double.NaN

internal fun String.toCoreVolume(): Int? = toCoreNumber().takeIf { it.isFinite() }?.toInt()

// The (index, url, imageUrl, uri) constructor and index are the ones every app has
@Suppress("DEPRECATION")
internal fun Page.toLib(): LibPage = LibPage(index, url, imageUrl, null).also {
    if (AppSupport.pageMusic) it.musicKey = musicKey
}

@Suppress("DEPRECATION")
internal fun LibPage.toCore(): Page = Page(index, url, imageUrl, musicKey = if (AppSupport.pageMusic) musicKey else null)

internal fun MangasPage.toLib(): LibMangasPage = LibMangasPage(mangas.map { it.toLib() }, hasNextPage)

internal fun LibMangasPage.toCore(): MangasPage = MangasPage(mangas.map { it.toCore() }, hasNextPage)

// As the app splits a pre-1.7 joined value
private fun String?.splitList(): List<String> = this?.split(", ")?.map { it.trim() }?.filterNot { it.isBlank() }?.distinct().orEmpty()

private fun SChapter.Thumbnail.toLib(): LibSChapter.Thumbnail = LibSChapter.Thumbnail(url, aspectRatio)

private fun LibSChapter.Thumbnail.toCore(): SChapter.Thumbnail = SChapter.Thumbnail(url, aspectRatio)

private fun SChapter.ContentAccess.toLib(): LibSChapter.ContentAccess = when (this) {
    SChapter.ContentAccess.Open -> LibSChapter.ContentAccess.Open
    SChapter.ContentAccess.Unlocked -> LibSChapter.ContentAccess.Unlocked
    SChapter.ContentAccess.Locked -> LibSChapter.ContentAccess.Locked
    is SChapter.ContentAccess.Scheduled -> LibSChapter.ContentAccess.Scheduled(unlockAt)
}

// A state a newer app adds reads back as Open
private fun LibSChapter.ContentAccess.toCore(): SChapter.ContentAccess = when (this) {
    LibSChapter.ContentAccess.Unlocked -> SChapter.ContentAccess.Unlocked
    LibSChapter.ContentAccess.Locked -> SChapter.ContentAccess.Locked
    is LibSChapter.ContentAccess.Scheduled -> SChapter.ContentAccess.Scheduled(unlockAt)
    else -> SChapter.ContentAccess.Open
}

// Enums by name, so a value a newer app adds reads back as null
private fun SManga.ContentRating.toLib(): LibSManga.ContentRating = LibSManga.ContentRating.valueOf(name)

private fun LibSManga.ContentRating.toCore(): SManga.ContentRating? = SManga.ContentRating.entries.find { it.name == name }

private fun SManga.ReadingMode.toLib(): LibSManga.ReadingMode = LibSManga.ReadingMode.valueOf(name)

private fun LibSManga.ReadingMode.toCore(): SManga.ReadingMode? = SManga.ReadingMode.entries.find { it.name == name }

private fun SManga.Trackers.toLib(): Map<LibSManga.Tracker, String> = listOfNotNull(
    aniList?.let { LibSManga.Tracker.AniList to it },
    bangumi?.let { LibSManga.Tracker.Bangumi to it },
    comick?.let { LibSManga.Tracker.Comick to it },
    hikka?.let { LibSManga.Tracker.Hikka to it },
    kitsu?.let { LibSManga.Tracker.Kitsu to it },
    mangaBaka?.let { LibSManga.Tracker.MangaBaka to it },
    mangaUpdates?.let { LibSManga.Tracker.MangaUpdates to it },
    myAnimeList?.let { LibSManga.Tracker.MyAnimeList to it },
    shikimori?.let { LibSManga.Tracker.Shikimori to it },
    animePlanet?.let { LibSManga.Tracker.AnimePlanet to it },
    novelUpdates?.let { LibSManga.Tracker.NovelUpdates to it },
).toMap()

private fun Map<LibSManga.Tracker, String>.toCore() = SManga.Trackers(
    aniList = this[LibSManga.Tracker.AniList],
    bangumi = this[LibSManga.Tracker.Bangumi],
    comick = this[LibSManga.Tracker.Comick],
    hikka = this[LibSManga.Tracker.Hikka],
    kitsu = this[LibSManga.Tracker.Kitsu],
    mangaBaka = this[LibSManga.Tracker.MangaBaka],
    mangaUpdates = this[LibSManga.Tracker.MangaUpdates],
    myAnimeList = this[LibSManga.Tracker.MyAnimeList],
    shikimori = this[LibSManga.Tracker.Shikimori],
    animePlanet = this[LibSManga.Tracker.AnimePlanet],
    novelUpdates = this[LibSManga.Tracker.NovelUpdates],
)

private fun UpdateStrategy.toLib(): LibUpdateStrategy = when (this) {
    UpdateStrategy.ALWAYS_UPDATE -> LibUpdateStrategy.ALWAYS_UPDATE
    UpdateStrategy.ONLY_FETCH_ONCE -> LibUpdateStrategy.ONLY_FETCH_ONCE
}

private fun LibUpdateStrategy.toCore(): UpdateStrategy = when (this) {
    LibUpdateStrategy.ALWAYS_UPDATE -> UpdateStrategy.ALWAYS_UPDATE
    LibUpdateStrategy.ONLY_FETCH_ONCE -> UpdateStrategy.ONLY_FETCH_ONCE
}

// The app's status values, as the lib's SManga constants define them; older apps get the nearest they have
private fun SManga.Status.toLib(): Int = when (this) {
    SManga.Status.UNKNOWN -> 0
    SManga.Status.ONGOING -> 1
    SManga.Status.COMPLETED -> 2
    SManga.Status.LICENSED -> 3
    SManga.Status.PUBLISHING_FINISHED -> 4
    SManga.Status.CANCELLED -> 5
    SManga.Status.ON_HIATUS -> 6
    SManga.Status.DROPPED -> if (AppSupport.droppedUpcoming) 7 else 5
    SManga.Status.UPCOMING -> if (AppSupport.droppedUpcoming) 8 else 0
}

private fun Int.toCoreStatus(): SManga.Status = when (this) {
    1 -> SManga.Status.ONGOING
    2 -> SManga.Status.COMPLETED
    3 -> SManga.Status.LICENSED
    4 -> SManga.Status.PUBLISHING_FINISHED
    5 -> SManga.Status.CANCELLED
    6 -> SManga.Status.ON_HIATUS
    7 -> SManga.Status.DROPPED
    8 -> SManga.Status.UPCOMING
    else -> SManga.Status.UNKNOWN
}
