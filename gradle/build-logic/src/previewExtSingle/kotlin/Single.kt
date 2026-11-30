package keiyoushi.source

import eu.kanade.tachiyomi.source.ResolvableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.preview.PreviewSupport
import keiyoushi.preview.gen.eu.kanade.tachiyomi.source.ResolvableSourceOverrides

abstract class SingleBase :
    HttpSource(),
    ResolvableSource {
    override fun canResolve(url: String) = true

    override fun resolve(url: String): ResolvableSource.Resource? = ResolvableSource.Resource.Nothing

    override suspend fun fetch(url: String): ResolvableSource.Resource = ResolvableSource.Resource.Nothing
}

/** What KSP generates for one abstract source implementing a preview interface: `Generated` is the factory. */
internal class Generated : SourceFactory {
    override fun createSources(): List<Source> = listOf(
        if (PreviewSupport.hasClasses("eu.kanade.tachiyomi.source.ResolvableSource", "eu.kanade.tachiyomi.source.ResolvableSource\$Resource")) `GeneratedSource$Preview`() else GeneratedSource(),
    )
}

internal open class GeneratedSource : SingleBase() {
    override val id = 99L
    override val name = "single"
}

@Suppress("ktlint:standard:class-naming")
internal class `GeneratedSource$Preview` :
    GeneratedSource(),
    ResolvableSource {
    override fun resolve(url: String): ResolvableSource.Resource? = ResolvableSourceOverrides.resolve(this, url)
}
