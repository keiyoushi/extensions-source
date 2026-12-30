package eu.kanade.tachiyomi.extension.all.webtoons

// The audio id playing on each page, or null, as the site's player plays them
internal fun List<EpisodeBgm>.trackPerPage(imageUrls: List<String>, pageCount: Int): List<String?> {
    fun anchor(image: String) = if (image.isEmpty()) null else imageUrls.indexOfFirst { image in it }.takeIf { it >= 0 }

    val first = firstOrNull()
    if (first != null && anchor(first.playImageUrl) == null && anchor(first.stopImageUrl) == null) {
        return List(pageCount) { first.audioId }
    }

    val tracks = map { Triple(it.audioId, anchor(it.playImageUrl) ?: 0, anchor(it.stopImageUrl)) }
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
