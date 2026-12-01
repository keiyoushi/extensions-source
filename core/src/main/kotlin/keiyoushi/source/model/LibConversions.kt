package keiyoushi.source.model

import keiyoushi.utils.fallbackDescription
import eu.kanade.tachiyomi.source.model.MangasPage as LibMangasPage
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga

// The by-hand part of the conversions between core's models and the app's; the rest is generated with the models
// (compiler/.../ModelProcessor.kt, BY_HAND there): url and title the app may leave unset, the description with what
// the app can't show itself, the lock mark on a locked chapter's name, statuses the app lacks, and the legacy
// aliases of ModelExtras.kt. An alias is only ever the source's: from the app, only the 1.7 member is filled (from
// the app's legacy text when it lacks the member), and a model handed back unchanged keeps the app's legacy text.

internal fun SManga.toLibByHand(lib: LibSManga) {
    // An unset url or title stays unset, as the app expects of a details-only manga
    if (url.isNotEmpty()) lib.url = url
    if (title.isNotEmpty()) lib.title = title
    lib.description = fallbackDescription()
    // An app with the older score, but not the rating, gets the rating's percentile
    @Suppress("DEPRECATION")
    if (!AppSupport.rating && AppSupport.score) lib.score = rating?.score
    lib.status = when {
        status == SManga.DROPPED && !AppSupport.mangaDropped -> SManga.CANCELLED
        status == SManga.UPCOMING && !AppSupport.mangaUpcoming -> SManga.UNKNOWN
        else -> status
    }
    val genresUnchanged = genres == appGenres.orEmpty()
    lib.genre = (if (genreWritten) sourceGenre else appGenre.takeIf { genresUnchanged }) ?: genres.joinToString().ifEmpty { null }
    // genre is a comma-joined list, as the app splits it
    if (AppSupport.genres && genreWritten && genresUnchanged) lib.genres = sourceGenre.splitList()
}

internal fun LibSManga.toCoreByHand(core: SManga) {
    core.url = runCatching { url }.getOrDefault("")
    core.title = runCatching { title }.getOrDefault("")
    core.description = description
    if (!AppSupport.genres) core.genres = genre.splitList()
    core.appGenre = genre
    core.appGenres = core.genres
}

internal fun SChapter.toLibByHand(lib: LibSChapter) {
    lib.name = if (!AppSupport.contentAccess && contentAccess.isLocked()) "🔒 $name" else name
    val numberUnchanged = number == appNumber
    lib.chapter_number = sourceChapterNumber ?: appChapterNumber.takeIf { numberUnchanged } ?: number?.toFloatOrNull() ?: -1f
    val scanlatorsUnchanged = scanlators == appScanlators.orEmpty()
    lib.scanlator = (if (scanlatorWritten) sourceScanlator else appScanlator.takeIf { scanlatorsUnchanged }) ?: scanlators.joinToString().ifEmpty { null }
    if (AppSupport.number && numberUnchanged) sourceChapterNumber?.let { lib.number = it.toNumber() }
    // scanlator is one group's name (or several the source joined its own way): never split
    if (AppSupport.scanlators && scanlatorWritten && scanlatorsUnchanged) lib.scanlators = listOfNotNull(sourceScanlator)
}

internal fun LibSChapter.toCoreByHand(core: SChapter) {
    core.name = name
    // number only from the app's own member: the app's chapter_number may be its parse of the name
    if (!AppSupport.scanlators) core.scanlators = listOfNotNull(scanlator?.takeIf(String::isNotBlank))
    core.appChapterNumber = chapter_number
    core.appScanlator = scanlator
    core.appNumber = core.number
    core.appScanlators = core.scanlators
}

private fun SChapter.ContentAccess.isLocked() = when (this) {
    SChapter.ContentAccess.Open, SChapter.ContentAccess.Unlocked -> false
    SChapter.ContentAccess.Locked -> true
    is SChapter.ContentAccess.Scheduled -> unlockAt.toEpochMilliseconds() > System.currentTimeMillis()
}

internal fun MangasPage.toLib() = LibMangasPage(mangas.map { it.toLib() }, hasNextPage)

// Plain decimal text: 20240102f is "20240102", not "2.0240102E7"
private fun Float.toNumber() = takeIf { it >= 0 }?.let { java.math.BigDecimal(it.toString()).stripTrailingZeros().toPlainString() }

private fun String?.splitList() = this?.split(",")?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
