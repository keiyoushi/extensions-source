package eu.kanade.tachiyomi.extension.en.underdogsscans

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class LinkedDataDto(@SerialName("@graph") private val graph: List<NodeDto>) {
    val artist get() = graph.firstNotNullOfOrNull { it.illustrator }?.name
}

@Serializable
class NodeDto(val illustrator: PersonDto?)

@Serializable
class PersonDto(val name: String)

@Serializable
class GenreDto(val name: String, val slug: String)
