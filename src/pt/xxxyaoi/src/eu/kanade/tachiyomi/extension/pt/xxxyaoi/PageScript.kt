package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import app.cash.quickjs.QuickJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** An inline script of a page, with the elements and styles it reads there. */
@Serializable
internal class PageScript private constructor(
    private val script: String,
    private val url: String,
    private val css: String,
    private val elements: List<Map<String, String>>,
) {
    /** Runs the script as the page would; [query] is what it finds in the page's address. */
    fun run(query: Map<String, String> = emptyMap()): ScriptResult {
        val page = javaClass.getResource("/assets/page.js")!!.readText()
        return QuickJs.create().use { it.evaluate("($page)(${toJsonString()}, ${query.toJsonString()})") as String }.parseAs()
    }

    companion object {
        /** The script that reads the `data-` attributes of the elements matching [selector], which come first in its results. */
        fun reading(document: Document, selector: String): PageScript? {
            val targets = document.select(selector)
            val names = targets.flatMap { element -> element.dataNames() }.toSet()
            val script = document.select("script:not([src])").map { it.data() }
                .maxByOrNull { script -> names.count { it in script } }
                ?.takeIf { script -> names.any { it in script } } ?: return null
            val others = document.select("[^data-]").filter { element -> element.dataNames().any { it in script } }
            return PageScript(
                script = script,
                url = document.location(),
                css = document.select("style[id]").filter { it.id() in script }.joinToString("") { it.data() },
                elements = (targets + others).distinct().map { element ->
                    element.attributes().associate { it.key to it.value } + ("tagName" to element.tagName().uppercase())
                },
            )
        }

        private fun Element.dataNames() = attributes().map { it.key }.filter { it.startsWith("data-") }
    }
}

/** What a script did: the `href` of each element, the requests and cookies it made and the sitekey it gave Turnstile. */
@Serializable
internal class ScriptResult(
    val hrefs: List<String?>,
    val requests: List<ScriptRequest>,
    val cookies: List<String>,
    val siteKey: String?,
)

@Serializable
internal class ScriptRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val fields: List<List<String>> = emptyList(),
)
