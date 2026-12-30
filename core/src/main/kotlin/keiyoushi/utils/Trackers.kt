package keiyoushi.utils

import keiyoushi.source.model.SManga
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The tracker ids in a manga's links, for `SManga.trackers`: `https://anilist.co/manga/30013/ONE-PIECE` gives the
 * AniList id `30013`. Links to other sites are ignored, and so is a tracker linked with two different ids.
 *
 * MangaUpdates links hold the id in base 36, which is converted to the number its API uses. Its old numeric ids and
 * Kitsu links with a slug in place of the id are ignored.
 */
fun Iterable<String?>.toTrackers(): SManga.Trackers {
    val urls = mapNotNull { it?.toHttpUrlOrNull() }

    fun id(vararg hosts: String, path: String?, transform: (String) -> String? = { it }): String? = urls
        .filter { it.host.removePrefix("www.") in hosts }
        .mapNotNull { it.segmentAfter(path)?.let(transform) }
        .distinct()
        .singleOrNull()

    return SManga.Trackers(
        aniList = id("anilist.co", path = "manga", transform = ::numericId),
        bangumi = id("bgm.tv", "bangumi.tv", "chii.in", path = "subject", transform = ::numericId),
        comick = id("comick.dev", "comick.io", path = "comic"),
        hikka = id("hikka.io", path = "manga"),
        kitsu = id("kitsu.app", "kitsu.io", path = "manga", transform = ::numericId),
        mangaBaka = id("mangabaka.org", "mangabaka.dev", path = null, transform = ::numericId),
        mangaUpdates = id("mangaupdates.com", path = "series", transform = ::mangaUpdatesId),
        myAnimeList = id("myanimelist.net", path = "manga", transform = ::numericId),
        // Some ids carry a letter in front or the title behind: "z126287-chainsaw-man"
        shikimori = id("shikimori.one", "shikimori.io", "shikimori.me", path = "mangas") { SHIKIMORI_ID_REGEX.find(it)?.groupValues?.get(1) },
        animePlanet = id("anime-planet.com", path = "manga"),
        novelUpdates = id("novelupdates.com", path = "series"),
    )
}

private fun HttpUrl.segmentAfter(path: String?): String? = when (path) {
    null -> pathSegments.first()
    pathSegments.first() -> pathSegments.getOrNull(1)
    // "https://www.mangaupdates.com/series.html?id=9dvc1hr"
    pathSegments.first().removeSuffix(".html") -> queryParameter("id")
    else -> null
}?.ifEmpty { null }

private fun numericId(segment: String): String? = segment.takeIf { it.all(Char::isDigit) }

private fun mangaUpdatesId(segment: String): String? = segment.takeUnless { it.all(Char::isDigit) }?.toLongOrNull(36)?.toString()

private val SHIKIMORI_ID_REGEX = Regex("""^[a-z]*(\d+)""")
