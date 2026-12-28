package eu.kanade.tachiyomi.extension.es.ragnarokscanlation

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonString
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.time.Duration.Companion.minutes

@Source
abstract class RagnarokScanlation : Madara() {
    override val mangaSubString = "series"
    override val chapterMode = ChapterMode.MangaAjax

    override suspend fun fetchChapterDocument(chapterUrl: String): Document {
        val document = super.fetchChapterDocument(chapterUrl)
        if (document.selectFirst(".velnio-gate") == null) return document

        val script = """
            (() => {
                const expected = new URL(${chapterUrl.toJsonString()});
                const chapterPath = url => url.pathname.replace(/\/$/, '');
                if (location.origin !== expected.origin ||
                    chapterPath(location) !== chapterPath(expected)) return null;
                if (document.querySelector('.velnio-gate')) return 'gate';
                if (document.readyState === 'loading') return null;
                const pages = document.querySelectorAll(${pageListParseSelector.toJsonString()});
                if (!pages.length) return null;
                for (const page of pages) {
                    if (!page.querySelector('img[src]')?.getAttribute('src')) return null;
                }
                return document.documentElement.outerHTML;
            })()
            """.trimIndent()
        val html = runWebView<String>(timeout = 2.minutes) {
            var shown = false
            poll {
                // A rotation hides the WebView until the next call.
                if (shown) showToUser()
                evaluateJs(script) { value ->
                    when (val result = value.parseAs<String?>()) {
                        "gate" -> if (!shown) {
                            shown = showToUser()
                            if (!shown) reject(IOException("Abre el capítulo en WebView para completar los anuncios."))
                        }
                        null -> Unit
                        else -> resolve(result)
                    }
                }
            }
            loadUrl(chapterUrl)
        }
        return html.asJsoup(chapterUrl)
    }
}
