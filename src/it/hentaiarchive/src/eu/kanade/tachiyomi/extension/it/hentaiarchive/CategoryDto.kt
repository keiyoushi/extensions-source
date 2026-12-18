package eu.kanade.tachiyomi.extension.it.hentaiarchive

import kotlinx.serialization.Serializable

@Serializable
class CategoryDto(
    val name: String,
    val slug: String,
    val link: String,
)
