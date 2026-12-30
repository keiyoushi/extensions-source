package eu.kanade.tachiyomi.extension.fr.blackarmy

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ReaderResponseDto(
    val data: ReaderDto,
)

@Serializable
class ReaderDto(
    val locked: Boolean,
    @SerialName("unlock_date") val unlockDate: String?,
    val images: List<String> = emptyList(),
)
