package keiyoushi.source

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import plain.ShimSource
import plain.UntouchedSource

class Generated : SourceFactory {
    override fun createSources(): List<Source> = listOf(ShimSource(), UntouchedSource())
}
