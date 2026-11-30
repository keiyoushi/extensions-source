package eu.kanade.tachiyomi.extension.id.ainzscansid

import eu.kanade.tachiyomi.multisrc.loneseal.ChapterPagesResponseDto
import eu.kanade.tachiyomi.multisrc.loneseal.LoneSeal
import keiyoushi.annotation.Source
import okhttp3.HttpUrl.Companion.toHttpUrl

private val adRegex = """99[579](?:-\d+)?\.jpe?g|00\.[01]\.jpg""".toRegex()

@Source
abstract class AinzScansID : LoneSeal() {
    override val includeProjectOnlyFilter = true
    override val overloadedGenres = super.overloadedGenres + setOf("adventure")

    override fun toPageList(dto: ChapterPagesResponseDto) = super.toPageList(dto)
        .filterNot { adRegex.matches(it.imageUrl!!.toHttpUrl().pathSegments.last()) }
}
