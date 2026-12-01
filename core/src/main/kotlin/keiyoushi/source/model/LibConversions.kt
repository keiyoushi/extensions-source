package keiyoushi.source.model

import keiyoushi.utils.MarkdownDescription
import java.math.BigDecimal
import eu.kanade.tachiyomi.source.model.MangasPage as LibMangasPage
import eu.kanade.tachiyomi.source.model.Page as LibPage
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga
import eu.kanade.tachiyomi.source.model.ThumbnailInfo as LibThumbnailInfo

/**
 * Which of the lib's newer members the app has. An app has one when it declares it with the lib's name and JVM
 * signature; a member it lacks must never be touched, it throws a LinkageError.
 */
internal object AppSupport {
    private fun setters(cls: Class<*>): Set<String> = cls.methods
        .filter { it.parameterTypes.size == 1 }
        .mapTo(HashSet()) { "${it.name}(${it.parameterTypes[0].name})" }

    private val manga by lazy { setters(LibSManga::class.java) }
    private val chapter by lazy { setters(LibSChapter::class.java) }
    private val page by lazy { setters(LibPage::class.java) }

    private const val MODEL = "eu.kanade.tachiyomi.source.model"

    val altTitles by lazy { "setAltTitles(java.util.List)" in manga }
    val banner by lazy { "setBanner(java.lang.String)" in manga }
    val mangaLanguage by lazy { "setLanguage(java.lang.String)" in manga }
    val originalLanguage by lazy { "setOriginalLanguage(java.lang.String)" in manga }
    val sexualContent by lazy { "setSexualContent($MODEL.SManga\$SexualContent)" in manga }
    val score by lazy { "setScore(java.lang.Integer)" in manga }
    val genres by lazy { "setGenres(java.util.List)" in manga }
    val readingMode by lazy { "setReadingMode($MODEL.SManga\$ReadingMode)" in manga }
    val rating by lazy { "setRating($MODEL.SManga\$Rating)" in manga }
    val trackers by lazy { "setTrackers(java.util.Map)" in manga }
    val links by lazy { "setLinks(java.util.List)" in manga }

    val number by lazy { "setNumber(java.lang.String)" in chapter }
    val volume by lazy { "setVolume(java.lang.String)" in chapter }
    val scanlators by lazy { "setScanlators(java.util.List)" in chapter }
    val chapterLanguage by lazy { "setLanguage(java.lang.String)" in chapter }
    val contentAccess by lazy { "setContentAccess($MODEL.SChapter\$ContentAccess)" in chapter }
    val note by lazy { "setNote(java.lang.String)" in chapter }
    val thumbnail by lazy { "setThumbnail($MODEL.ThumbnailInfo)" in chapter }

    val backgroundMusicUrl by lazy { "setBackgroundMusicUrl(java.lang.String)" in page }
}

internal fun SManga.toLib(): LibSManga = LibSManga.create().also {
    it.url = url
    it.title = title
    it.thumbnail_url = thumbnail_url
    it.artist = artist
    it.author = author
    it.status = status
    it.description = fallbackDescription()
    it.genre = genres.joinToString().ifEmpty { null }
    it.update_strategy = update_strategy
    it.memo = memo
    it.initialized = initialized

    if (AppSupport.altTitles) it.altTitles = altTitles
    if (AppSupport.banner) it.banner = banner
    if (AppSupport.mangaLanguage) it.language = language
    if (AppSupport.originalLanguage) it.originalLanguage = originalLanguage
    if (AppSupport.sexualContent) it.sexualContent = LibSManga.SexualContent.valueOf(sexualContent.name)
    if (AppSupport.score) it.score = score
    if (AppSupport.genres) it.genres = genres
    if (AppSupport.readingMode) it.readingMode = readingMode?.let { mode -> LibSManga.ReadingMode.valueOf(mode.name) }
    if (AppSupport.rating) it.rating = rating?.let { r -> LibSManga.Rating(r.value, r.max, r.votes) }
    if (AppSupport.trackers) it.trackers = trackers
    if (AppSupport.links) it.links = links.map { l -> LibSManga.Link(l.label, l.url, l.language) }
}

/** The description, with what the app can't show itself put in where it has a place: rating, alt titles, links. */
private fun SManga.fallbackDescription(): String? {
    val appShowsRating = (AppSupport.rating && rating != null) || (AppSupport.score && score != null)
    val shownRating = if (appShowsRating) null else rating ?: score?.let { SManga.Rating(it / 10.0, 10) }
    val shownAltTitles = altTitles.takeUnless { AppSupport.altTitles }.orEmpty()
    val shownLinks = links.takeUnless { AppSupport.links }.orEmpty()
    if (shownRating == null && shownAltTitles.isEmpty() && shownLinks.isEmpty()) return description

    return MarkdownDescription.Builder()
        .rating(shownRating?.value, shownRating?.max ?: 10, shownRating?.votes)
        .markdown(description)
        .altTitles(shownAltTitles)
        .links(shownLinks.map { it.label to it.url })
        .build()
}

internal fun LibSManga.toCore(): SManga = SManga().also {
    it.url = url
    // The app's SManga leaves title unset when it only knows the url
    it.title = runCatching { title }.getOrDefault("")
    it.thumbnail_url = thumbnail_url
    it.artist = artist
    it.author = author
    it.status = status
    it.description = description
    it.update_strategy = update_strategy
    it.memo = memo
    it.initialized = initialized

    if (AppSupport.altTitles) it.altTitles = altTitles
    if (AppSupport.banner) it.banner = banner
    if (AppSupport.mangaLanguage) it.language = language
    if (AppSupport.originalLanguage) it.originalLanguage = originalLanguage
    if (AppSupport.sexualContent) it.sexualContent = SManga.SexualContent.valueOf(sexualContent.name)
    if (AppSupport.score) it.score = score
    it.genres = (if (AppSupport.genres) genres else null).orEmpty().ifEmpty { genre.splitList() }
    if (AppSupport.readingMode) it.readingMode = readingMode?.let { mode -> SManga.ReadingMode.valueOf(mode.name) }
    if (AppSupport.rating) it.rating = rating?.let { r -> SManga.Rating(r.value, r.max, r.votes) }
    if (AppSupport.trackers) it.trackers = trackers
    if (AppSupport.links) it.links = links.map { l -> SManga.Link(l.label, l.url, l.language) }
}

internal fun SChapter.toLib(): LibSChapter = LibSChapter.create().also {
    it.url = url
    it.name = if (!AppSupport.contentAccess && contentAccess.isLocked()) "🔒 $name" else name
    it.chapter_number = number?.toFloatOrNull() ?: -1f
    it.scanlator = scanlators.joinToString().ifEmpty { null }
    it.date_upload = date_upload
    it.memo = memo

    if (AppSupport.volume) it.volume = volume
    if (AppSupport.number) it.number = number
    if (AppSupport.scanlators) it.scanlators = scanlators
    if (AppSupport.chapterLanguage) it.language = language
    if (AppSupport.contentAccess) it.contentAccess = contentAccess.toLib()
    if (AppSupport.note) it.note = note
    if (AppSupport.thumbnail) it.thumbnail = thumbnail?.let { t -> LibThumbnailInfo(t.url, t.aspectRatio) }
}

private fun SChapter.ContentAccess.isLocked() = when (this) {
    SChapter.ContentAccess.Open, SChapter.ContentAccess.Unlocked -> false
    SChapter.ContentAccess.Locked -> true
    is SChapter.ContentAccess.Scheduled -> unlockAt.toEpochMilliseconds() > System.currentTimeMillis()
}

private fun SChapter.ContentAccess.toLib() = when (this) {
    SChapter.ContentAccess.Open -> LibSChapter.ContentAccess.Open
    SChapter.ContentAccess.Unlocked -> LibSChapter.ContentAccess.Unlocked
    SChapter.ContentAccess.Locked -> LibSChapter.ContentAccess.Locked
    is SChapter.ContentAccess.Scheduled -> LibSChapter.ContentAccess.Scheduled(unlockAt)
}

internal fun LibSChapter.toCore(): SChapter = SChapter().also {
    it.url = url
    it.name = name
    it.date_upload = date_upload
    it.memo = memo

    it.number = (if (AppSupport.number) number else null) ?: chapter_number.takeIf { n -> n >= 0 }?.toNumberString()
    it.scanlators = (if (AppSupport.scanlators) scanlators else null).orEmpty().ifEmpty { scanlator.splitList() }
    if (AppSupport.volume) it.volume = volume
    if (AppSupport.chapterLanguage) it.language = language
    if (AppSupport.contentAccess) {
        it.contentAccess = when (val access = contentAccess) {
            LibSChapter.ContentAccess.Open -> SChapter.ContentAccess.Open
            LibSChapter.ContentAccess.Unlocked -> SChapter.ContentAccess.Unlocked
            LibSChapter.ContentAccess.Locked -> SChapter.ContentAccess.Locked
            is LibSChapter.ContentAccess.Scheduled -> SChapter.ContentAccess.Scheduled(access.unlockAt)
        }
    }
    if (AppSupport.note) it.note = note
    if (AppSupport.thumbnail) it.thumbnail = thumbnail?.let { t -> SChapter.Thumbnail(t.url, t.aspectRatio) }
}

internal fun Page.toLib(): LibPage = LibPage(index, url, imageUrl).also {
    if (AppSupport.backgroundMusicUrl) it.backgroundMusicUrl = backgroundMusicUrl
}

internal fun LibPage.toCore() = Page(index, url, imageUrl, if (AppSupport.backgroundMusicUrl) backgroundMusicUrl else null)

internal fun MangasPage.toLib() = LibMangasPage(mangas.map { it.toLib() }, hasNextPage)

private fun String?.splitList() = this?.split(",")?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()

private fun Float.toNumberString() = BigDecimal(toString()).stripTrailingZeros().toPlainString()
