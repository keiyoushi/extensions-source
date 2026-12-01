package eu.kanade.tachiyomi.extension.all.webtoons

import org.junit.Assert.assertEquals
import org.junit.Test

// Anchor shapes from the site's episodeBgmList: Bad Born Blood ep 1, Caster ch 3, Dreamwalker ep 1.
class BackgroundMusicTest {

    private fun path(n: Int) = "/20181004_$n/15386125${n}_JPEG/$n.jpg"
    private val images = List(10) { "https://webtoon-phinf.pstatic.net${path(it)}?type=q90" }

    private fun bgm(id: String, play: Int? = null, stop: Int? = null) = EpisodeBgm(id, play?.let(::path).orEmpty(), stop?.let(::path).orEmpty())

    @Test
    fun wholeEpisode() {
        // One extra page after the images (author's notes)
        assertEquals(List(11) { "a" }, listOf(bgm("a")).trackPerPage(images, 11))
    }

    @Test
    fun chained() {
        val tracks = listOf(bgm("a", stop = 3), bgm("b", play = 3, stop = 7), bgm("c", play = 7))
        assertEquals(
            listOf("a", "a", "a", "b", "b", "b", "b", "c", "c", "c"),
            tracks.trackPerPage(images, 10),
        )
    }

    @Test
    fun silentGaps() {
        val tracks = listOf(bgm("a", play = 0, stop = 2), bgm("b", play = 4, stop = 6), bgm("c", play = 7, stop = 9))
        assertEquals(
            listOf("a", "a", null, null, "b", "b", null, "c", "c", null),
            tracks.trackPerPage(images, 10),
        )
    }

    @Test
    fun unmatchedAnchorIsEpisodeStartOrEnd() {
        assertEquals(List(5) { "b" }, listOf(EpisodeBgm("b", "/missing.jpg", "/missing2.jpg")).trackPerPage(images.take(5), 5))
    }

    @Test
    fun startReplacesPlayingTrack() {
        // "a" doesn't resume once "b" stops
        val tracks = listOf(bgm("b", play = 2, stop = 4), bgm("a", stop = 8))
        assertEquals(
            listOf("a", "a", "b", "b", null, null, null, null, null, null),
            tracks.trackPerPage(images, 10),
        )
    }

    @Test
    fun stopOfAnotherTrackKeepsPlaying() {
        val tracks = listOf(bgm("a", stop = 6), bgm("b", play = 2, stop = 4))
        assertEquals(
            listOf("a", "a", "b", "b", null, null, null, null, null, null),
            tracks.trackPerPage(images, 10),
        )
        val late = listOf(bgm("a", stop = 3), bgm("b", play = 1, stop = 5))
        assertEquals(listOf("a", "b", "b", "b", "b", null), late.trackPerPage(images.take(6), 6))
    }

    @Test
    fun sameStartFirstListedPlays() {
        assertEquals(List(3) { "a" }, listOf(bgm("a", play = 0), bgm("b", play = 0)).trackPerPage(images.take(3), 3))
    }

    @Test
    fun firstTrackWithoutStopPlaysAlone() {
        // The site's auto-play: the first track starts on the first image and never stops, the rest are ignored
        val tracks = listOf(bgm("a", play = 0), bgm("b", play = 4, stop = 6))
        assertEquals(List(11) { "a" }, tracks.trackPerPage(images, 11))
        val later = listOf(bgm("a", play = 2), bgm("b", play = 4, stop = 6))
        assertEquals(listOf(null, null, "a", "a", "b", "b", null, null, null, null), later.trackPerPage(images, 10))
    }

    @Test
    fun nullAnchors() {
        val tracks = listOf(EpisodeBgm("a", null, path(3)), EpisodeBgm("b", path(3), null))
        assertEquals(listOf("a", "a", "a", "b", "b"), tracks.trackPerPage(images.take(5), 5))
    }

    @Test
    fun noImages() {
        // Motion toons have no image list: every anchor misses, so the first track plays throughout
        assertEquals(listOf("a", "a"), listOf(bgm("a"), bgm("b", play = 1)).trackPerPage(emptyList(), 2))
    }
}
