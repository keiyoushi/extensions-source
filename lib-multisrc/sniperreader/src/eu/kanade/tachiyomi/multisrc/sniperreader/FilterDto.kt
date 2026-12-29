package eu.kanade.tachiyomi.multisrc.sniperreader

import kotlinx.serialization.Serializable

@Serializable
class FilterDto(
    val portals: Map<String, String>,
    val genres: Map<String, String>,
)
