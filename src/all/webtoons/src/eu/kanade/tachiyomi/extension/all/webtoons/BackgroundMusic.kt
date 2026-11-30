package eu.kanade.tachiyomi.extension.all.webtoons

/**
 * The track playing on each of [pageCount] pages, as an [EpisodeBgm.audioId] or null for silence, as the site's player
 * plays them reading down: a track starts on its play image, replacing the one playing, and stops on its stop image.
 * A first track that starts on the first image and has no stop image plays over the whole episode, alone.
 * [imageUrls] are the episode's images (their `data-url`), the first pages.
 */
internal fun List<EpisodeBgm>.trackPerPage(imageUrls: List<String>, pageCount: Int): List<String?> {
    fun anchor(image: String?) = imageUrls.indexOfFirst { !image.isNullOrEmpty() && image in it }.takeIf { it >= 0 }

    val tracks = map { Triple(it.audioId, anchor(it.playImageUrl) ?: 0, anchor(it.stopImageUrl)) }
    val first = tracks.firstOrNull()
    if (first != null && first.second == 0 && first.third == null) return List(pageCount) { first.first }

    var playing: String? = null
    return List(pageCount) { page ->
        for ((audioId, play, stop) in tracks) {
            if (play == page && playing != audioId) {
                playing = audioId
                break
            }
            if (stop == page && playing == audioId) playing = null
        }
        playing
    }
}
