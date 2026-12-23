@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import kotlinx.serialization.Serializable

@Serializable
class ReaderDto(
    val sources: List<ReaderSourceDto>,
)

@Serializable
class ReaderSourceDto(
    val images: List<String>,
)
