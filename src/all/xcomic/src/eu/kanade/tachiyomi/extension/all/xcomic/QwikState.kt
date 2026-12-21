package eu.kanade.tachiyomi.extension.all.xcomic

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import java.util.IdentityHashMap

/** A page's `qwik/state` script (Qwik 2 serializer, core/shared/serdes) decoded into JSON. */
class QwikState(state: JsonArray) {
    // Flat (type, value) pairs; root N sits at [2N, 2N + 1]. Nested arrays stay mutable for the deep-ref pass.
    private val data: MutableList<Any> = state.mapTo(mutableListOf(), ::toRaw)
    private val roots = arrayOfNulls<JsonElement>(data.size / 2)
    private val resolving = BooleanArray(data.size / 2)

    init {
        inlineDeepRefs()
    }

    /** Every object in the state that matches [predicate], each one once. */
    fun findObjects(predicate: (JsonObject) -> Boolean): List<JsonObject> {
        val found = mutableListOf<JsonObject>()
        val seen = IdentityHashMap<JsonElement, Unit>()
        fun walk(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    if (seen.put(element, Unit) != null) return
                    if (predicate(element)) found += element
                    element.values.forEach(::walk)
                }
                is JsonArray -> {
                    if (seen.put(element, Unit) != null) return
                    element.forEach(::walk)
                }
                else -> {}
            }
        }
        roots.indices.forEach { walk(root(it)) }
        return found
    }

    private class RawArray(val items: MutableList<Any>)

    private fun toRaw(element: JsonElement): Any = if (element is JsonArray) RawArray(element.mapTo(mutableListOf(), ::toRaw)) else element

    // A RootRef whose value is a space-separated path points into another root's value; Qwik moves that value
    // up to the referring root and leaves a plain RootRef at the old place (preprocess-state.ts).
    private fun inlineDeepRefs() {
        for (index in roots.indices) {
            val path = (data[2 * index + 1] as? JsonPrimitive)?.takeIf { it.isString && ' ' in it.content }
            if (typeAt(data, 2 * index) != ROOT_REF || path == null) continue

            var parent = data
            var type = ROOT_REF
            var value: Any = RawArray(data)
            var position = 0
            for (step in path.content.split(' ')) {
                parent = (value as RawArray).items
                position = step.toInt() * 2
                type = typeAt(parent, position)
                value = parent[position + 1]
                if (type == ROOT_REF) {
                    val target = refIndex(value)
                    type = typeAt(data, 2 * target)
                    value = data[2 * target + 1]
                }
            }
            parent[position] = JsonPrimitive(ROOT_REF)
            parent[position + 1] = JsonPrimitive(index)
            data[2 * index] = JsonPrimitive(type)
            data[2 * index + 1] = value
        }
    }

    private fun root(index: Int): JsonElement {
        roots[index]?.let { return it }
        // A root that refers back to itself while being built has no value yet
        if (resolving[index]) return JsonNull
        resolving[index] = true
        return resolve(typeAt(data, 2 * index), data[2 * index + 1]).also {
            roots[index] = it
            resolving[index] = false
        }
    }

    private fun resolve(type: Int, value: Any): JsonElement = when (type) {
        PLAIN -> value as JsonElement
        ROOT_REF -> root(refIndex(value))
        CONSTANT -> constants.getOrElse((value as JsonPrimitive).int) { JsonNull }
        ARRAY -> JsonArray((value as RawArray).items.chunked(2) { resolve(typeAt(it, 0), it[1]) })
        // Resolved entries alternate key and value; a trailing key has no value. An empty object's payload is 0.
        OBJECT -> JsonObject(
            (value as? RawArray)?.items.orEmpty().chunked(2) { resolve(typeAt(it, 0), it[1]) }.chunked(2).associate {
                val key = it[0]
                (if (key is JsonPrimitive) key.content else key.toString()) to it.getOrElse(1) { JsonNull }
            },
        )
        STORE -> (value as RawArray).items.let { resolve(typeAt(it, 0), it[1]) }
        else -> JsonNull
    }

    private fun typeAt(list: List<Any>, position: Int): Int = (list[position] as JsonPrimitive).int

    // RootRef values are a root index, or a string starting with one (JS parseInt)
    private fun refIndex(value: Any): Int = (value as JsonPrimitive).content.takeWhile(Char::isDigit).toInt()

    companion object {
        // Qwik's _constants, by index; framework markers and non-JSON numbers are null
        private val constants = listOf(
            JsonNull, JsonNull, JsonPrimitive(true), JsonPrimitive(false), JsonPrimitive(""),
            JsonArray(emptyList()), JsonObject(emptyMap()), JsonNull, JsonNull, JsonNull, JsonNull, JsonNull,
            JsonNull, JsonNull, JsonNull, JsonPrimitive(9007199254740991), JsonPrimitive(9007199254740990),
            JsonPrimitive(-9007199254740991), JsonPrimitive(":"), JsonPrimitive("."), JsonPrimitive("id"), JsonPrimitive("ref"),
        )

        private const val PLAIN = 0
        private const val ROOT_REF = 1
        private const val CONSTANT = 3
        private const val ARRAY = 4
        private const val OBJECT = 5
        private const val STORE = 35
    }
}
