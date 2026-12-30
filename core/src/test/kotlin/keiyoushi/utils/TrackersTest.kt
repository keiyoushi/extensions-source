package keiyoushi.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackersTest {
    @Test
    fun `ids from tracker links`() {
        val trackers = listOf(
            "https://anilist.co/manga/30013/ONE-PIECE/",
            "https://bangumi.tv/subject/975",
            "https://comick.dev/comic/u6NWlQJy",
            "https://hikka.io/manga/one-piece-1a2b3c",
            "https://kitsu.app/manga/38",
            "https://mangabaka.org/377",
            "https://www.mangaupdates.com/series/pb8uwds/one-piece",
            "https://myanimelist.net/manga/13/One_Piece",
            "https://shikimori.one/mangas/z13-one-piece",
            "https://www.anime-planet.com/manga/one-piece",
            "https://www.novelupdates.com/series/one-piece/",
            "https://mangadex.org/title/a1c7c817-4e59-43b7-9365-09675a149a6f",
            null,
        ).toTrackers()
        assertEquals("30013", trackers.aniList)
        assertEquals("975", trackers.bangumi)
        assertEquals("u6NWlQJy", trackers.comick)
        assertEquals("one-piece-1a2b3c", trackers.hikka)
        assertEquals("38", trackers.kitsu)
        assertEquals("377", trackers.mangaBaka)
        assertEquals("55099564912", trackers.mangaUpdates)
        assertEquals("13", trackers.myAnimeList)
        assertEquals("13", trackers.shikimori)
        assertEquals("one-piece", trackers.animePlanet)
        assertEquals("one-piece", trackers.novelUpdates)
    }

    @Test
    fun `old MangaUpdates links`() {
        assertEquals("20429731215", listOf("https://www.mangaupdates.com/series.html?id=9dvc1hr").toTrackers().mangaUpdates)
        assertNull(listOf("https://www.mangaupdates.com/series.html?id=148410").toTrackers().mangaUpdates)
        assertNull(listOf("https://www.mangaupdates.com/series.html?id=9dvc1hr", "https://www.mangaupdates.com/series/welrks1").toTrackers().mangaUpdates)
    }

    @Test
    fun `links without a usable id`() {
        val trackers = listOf(
            "https://anilist.co/anime/21",
            "https://kitsu.app/manga/one-piece",
            "https://www.mangaupdates.com/series.html?id=33",
            "https://myanimelist.net/manga/13",
            "https://myanimelist.net/manga/25",
        ).toTrackers()
        assertNull(trackers.aniList)
        assertNull(trackers.kitsu)
        assertNull(trackers.mangaUpdates)
        assertNull(trackers.myAnimeList)
    }
}
