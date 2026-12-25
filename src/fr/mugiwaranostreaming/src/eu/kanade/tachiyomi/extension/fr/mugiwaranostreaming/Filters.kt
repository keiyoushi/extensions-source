package eu.kanade.tachiyomi.extension.fr.mugiwaranostreaming

import eu.kanade.tachiyomi.source.model.Filter
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

interface JsonFilter {
    fun addTo(body: JsonObjectBuilder)
}

class SortFilter :
    Filter.Select<String>("Trier", arrayOf("Alphabétique", "Mieux notés")),
    JsonFilter {
    override fun addTo(body: JsonObjectBuilder) {
        body.put("orderBy", if (state == 0) "alpha" else "note")
    }
}

class OptionFilter(name: String) : Filter.CheckBox(name)

class OptionsFilter(name: String, private val key: String, options: List<String>) :
    Filter.Group<OptionFilter>(name, options.map(::OptionFilter)),
    JsonFilter {
    override fun addTo(body: JsonObjectBuilder) {
        body.put(key, state.filter { it.state }.map { it.name }.toJsonElement())
    }
}
