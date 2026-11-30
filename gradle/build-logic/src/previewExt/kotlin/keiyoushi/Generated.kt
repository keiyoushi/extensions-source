package keiyoushi.source

import eu.kanade.tachiyomi.source.ResolvableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.model.SManga
import ext.PlainSource
import ext.TestSource
import keiyoushi.preview.PreviewSupport
import keiyoushi.preview.gen.eu.kanade.tachiyomi.source.ResolvableSourceOverrides
import keiyoushi.preview.gen.eu.kanade.tachiyomi.source.online.HttpSourceOverrides

/** What KSP generates for a concrete source implementing a preview interface, next to one that doesn't. */
class Generated : SourceFactory {
    override fun createSources(): List<Source> = listOf(
        if (PreviewSupport.hasClasses("eu.kanade.tachiyomi.source.ResolvableSource", "eu.kanade.tachiyomi.source.ResolvableSource\$Resource", "eu.kanade.tachiyomi.source.model.SManga\$Rating")) {
            `TestSource$Preview`(name = "test")
        } else {
            TestSource(name = "test")
        },
        PlainSource(),
    )
}

@Suppress("ktlint:standard:class-naming")
private class `TestSource$Preview`(name: String) :
    TestSource(name = name),
    ResolvableSource {
    override fun resolve(url: String): ResolvableSource.Resource? = ResolvableSourceOverrides.resolve(this, url)

    override fun pageRating(page: Int): SManga.Rating? = HttpSourceOverrides.pageRating(this, page)

    override val cover: SManga.Rating?
        get() = HttpSourceOverrides.getCover(this)
}
