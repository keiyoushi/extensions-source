package eu.kanade.tachiyomi.extension.en.likemangas

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class Dto(
    @SerialName("list_chap") val listChap: String = "",
)
