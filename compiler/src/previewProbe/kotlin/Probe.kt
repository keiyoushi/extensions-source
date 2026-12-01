// Code using core's generated models the way sources, KeiSource and KSP's output do. ModelProcessorTest runs
// [Probe.run] on an app with every preview member (previewLib), one with older enum/sealed sets (previewOlder) and a
// stock one (previewStock).
@file:Suppress("unused")

package probe

import eu.kanade.tachiyomi.source.Source
import keiyoushi.source.ResolvableSource
import keiyoushi.source.ResolvableSourceToApp
import keiyoushi.source.model.AppSupport
import keiyoushi.source.model.Convert
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.ImageDecoder
import tachiyomix.source.Migration
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** A source as an extension writes it: it implements core's ResolvableSource and overrides getMigrations. */
open class ProbeSource :
    Source,
    ResolvableSource {
    override val id = 1L

    override val language = "en"

    override fun getMigrations(): List<Migration> = listOf(
        object : Migration {
            override val version = 2
        },
    )

    override fun canResolve(url: String) = url.startsWith("https://")

    override suspend fun getResourceCore(url: String): ResolvableSource.Resource = ResolvableSource.Resource.Manga(SManga.create().apply { title = url })
}

/** What KSP generates for it: the subclass the factory creates when the app has ResolvableSource. */
class ProbeSourcePreview :
    ProbeSource(),
    ResolvableSourceToApp

object Probe {
    fun run(): List<String> = buildList {
        val manga = SManga.create().apply {
            title = "t"
            altTitles = listOf("a", "b")
            sexualContent = SManga.SexualContent.Erotic
            rating = SManga.Rating(85, 3)
            externalLinks = listOf(SManga.ExternalLink("Site", "https://site.test"))
        }
        val lib = Convert.manga(manga)
        Convert.manga(lib).let { add("manga ${it.title} ${it.altTitles} ${it.sexualContent} ${it.rating} ${it.externalLinks}") }
        manga.sexualContent = SManga.SexualContent.Suggestive
        add("manga ${Convert.manga(Convert.manga(manga)).sexualContent}")

        val chapter = SChapter.create().apply {
            name = "c"
            contentAccess = SChapter.ContentAccess.Scheduled(5)
            thumbnail = SChapter.Thumbnail("https://thumb.test", 0.5)
        }
        Convert.chapter(Convert.chapter(chapter)).let { add("chapter ${it.contentAccess} ${it.thumbnail?.url} ${it.thumbnail?.aspectRatio}") }
        chapter.contentAccess = SChapter.ContentAccess.Locked
        add("chapter ${Convert.chapter(Convert.chapter(chapter)).contentAccess}")

        add("page ${Convert.page(Page(0, backgroundMusicUrl = "https://bgm.test")).let { AppSupport.backgroundMusicUrl }}")

        val update = Convert.update(lib, listOf(lib))
        add("update ${update.manga.title} ${AppSupport.mangaUpdateWithRelated}")

        add(
            "decode " + try {
                ImageDecoder.decode("x")
            } catch (e: IOException) {
                e.message
            },
        )

        // KSP's factory
        val source: Source = if (AppSupport.resolvableSource) ProbeSourcePreview() else ProbeSource()
        add("source ${source.id} ${source.javaClass.simpleName}")
        if (AppSupport.resolvableSource) {
            val app = source as eu.kanade.tachiyomi.source.ResolvableSource
            val resource = blocking { app.getResource("https://x") } as eu.kanade.tachiyomi.source.ResolvableSource.Resource.Manga
            add("resource ${app.canResolve("https://x")} ${resource.manga.title}")
            // An app with it calls the override; a stock app loads the source without loading Migration
            add("migrations ${source.getMigrations().map { it.version }}")
        }
        add("flags ${AppSupport.altTitles} ${AppSupport.contentAccess} ${AppSupport.contentAccessScheduled} ${AppSupport.mangaDropped}")
    }

    // The probe's suspend calls never suspend
    private fun <T> blocking(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }
}
