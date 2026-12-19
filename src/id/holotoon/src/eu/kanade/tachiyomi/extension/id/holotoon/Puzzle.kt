package eu.kanade.tachiyomi.extension.id.holotoon

import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

// The site renders the markup in a browser and reads one custom property back from each marked element,
// so the cascade (specificity, !important, inheritance, var() fallbacks) is replayed here
@Serializable
class Puzzle(
    private val css: String,
    private val html: String,
    private val prop: String,
    private val mark: String,
) {
    fun solve(): String {
        val body = Jsoup.parseBodyFragment(html).body()
        val declarations = parseDeclarations()
        val computed = HashMap<Element, Map<String, String>>()
        computeStyles(body, emptyMap(), declarations, computed)

        val values = body.select("[data-$mark]").associate { element ->
            element.attr("data-$mark").toInt() to computed[element]?.get("--$prop").orEmpty()
        }
        return (0..(values.keys.maxOrNull() ?: -1)).joinToString(".") { values[it].orEmpty() }
    }

    private fun parseDeclarations(): List<Declaration> {
        var order = 0
        return RULE_REGEX.findAll(css).flatMap { rule ->
            val selectors = rule.groupValues[1].split(',').map(String::trim)
            val properties = rule.groupValues[2].split(';').mapNotNull { property ->
                val name = property.substringBefore(':').trim()
                if (!name.startsWith("--")) return@mapNotNull null
                val raw = property.substringAfter(':').trim()
                val important = raw.endsWith("!important")
                Triple(name, raw.removeSuffix("!important").trim(), important)
            }
            selectors.flatMap { selector ->
                properties.map { (name, value, important) ->
                    Declaration(selector, specificity(selector), order++, name, value, important)
                }
            }
        }.toList()
    }

    private fun computeStyles(
        element: Element,
        inherited: Map<String, String>,
        declarations: List<Declaration>,
        output: MutableMap<Element, Map<String, String>>,
    ) {
        val winners = HashMap<String, Declaration>()
        declarations.filter { element.`is`(it.selector) }
            .forEach { declaration ->
                val current = winners[declaration.name]
                if (current == null || declaration.beats(current)) winners[declaration.name] = declaration
            }

        val resolving = HashSet<String>()
        fun lookup(name: String): String? {
            val winner = winners[name] ?: return inherited[name]
            if (!resolving.add(name)) return null
            var invalid = false
            val value = VAR_REGEX.replace(winner.value) { match ->
                val resolved = lookup(match.groupValues[1]) ?: match.groupValues[2].trim().takeIf(String::isNotEmpty)
                if (resolved == null) invalid = true
                resolved.orEmpty()
            }
            resolving.remove(name)
            return if (invalid) null else value
        }

        val computed = HashMap(inherited)
        winners.keys.forEach { name ->
            val value = lookup(name)
            if (value == null) computed.remove(name) else computed[name] = value
        }
        output[element] = computed
        element.children().forEach { computeStyles(it, computed, declarations, output) }
    }

    private fun specificity(selector: String): Int {
        var rest = NOT_REGEX.replace(selector, " $1 ")
        val pseudo = PSEUDO_REGEX.findAll(rest).count()
        rest = PSEUDO_REGEX.replace(rest, "")
        val ids = ID_REGEX.findAll(rest).count()
        rest = ID_REGEX.replace(rest, "")
        val classes = CLASS_REGEX.findAll(rest).count()
        rest = CLASS_REGEX.replace(rest, "")
        val types = rest.split(SEPARATOR_REGEX).count { it.isNotBlank() && it != "*" }
        return ids * 10_000 + (classes + pseudo) * 100 + types
    }

    private class Declaration(
        val selector: String,
        val specificity: Int,
        val order: Int,
        val name: String,
        val value: String,
        val important: Boolean,
    ) {
        fun beats(other: Declaration): Boolean = when {
            important != other.important -> important
            specificity != other.specificity -> specificity > other.specificity
            else -> order > other.order
        }
    }

    companion object {
        private val RULE_REGEX = Regex("""([^{}]+)\{([^{}]*)}""")
        private val VAR_REGEX = Regex("""var\(\s*(--[\w-]+)\s*(?:,([^)]*))?\)""")
        private val NOT_REGEX = Regex(""":not\(([^)]*)\)""")
        private val PSEUDO_REGEX = Regex(""":[\w-]+(?:\([^)]*\))?""")
        private val ID_REGEX = Regex("""#[\w-]+""")
        private val CLASS_REGEX = Regex("""\.[\w-]+""")
        private val SEPARATOR_REGEX = Regex("""[\s>+~]+""")
    }
}
