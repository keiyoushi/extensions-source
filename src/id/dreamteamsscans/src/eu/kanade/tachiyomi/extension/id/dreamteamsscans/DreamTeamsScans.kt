package eu.kanade.tachiyomi.extension.id.dreamteamsscans

import eu.kanade.tachiyomi.multisrc.loneseal.LoneSeal
import keiyoushi.annotation.Source

@Source
abstract class DreamTeamsScans : LoneSeal() {
    override val mangaUrlPrefix = "/"
    override val includeChapterTitle = true
    override val includeSeriesTagFilter = true
    override val overloadedGenres = super.overloadedGenres + setOf("yaoi")
}
