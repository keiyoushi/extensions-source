package eu.kanade.tachiyomi.extension.all.achymanga

import keiyoushi.utils.parseAs
import keiyoushi.utils.xorInPlace
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

@Serializable
class ManifestDto(private val d: String) {
    fun pageUrls(key: ByteArray): List<String> = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(d.replace('-', '+').replace('_', '/'))
        .xorInPlace(key)
        .decodeToString()
        .parseAs()
}

@Serializable
class SelectDto(
    val name: String,
    val label: String,
    val options: List<Pair<String, String>>,
)
