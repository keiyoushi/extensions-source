package eu.kanade.tachiyomi.extension.pt.montetai

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl

@Serializable
class SelectData(val name: String, val param: String, val options: List<Option>)

@Serializable
class Option(val name: String, val value: String)

class SelectFilter(private val data: SelectData) : Filter.Select<String>(data.name, data.options.map(Option::name).toTypedArray()) {
    fun addTo(url: HttpUrl.Builder) {
        val value = data.options[state].value
        if (value.isNotEmpty()) url.addQueryParameter(data.param, value)
    }
}
