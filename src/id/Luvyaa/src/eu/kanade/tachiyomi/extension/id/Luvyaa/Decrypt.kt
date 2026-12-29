@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import keiyoushi.utils.xorInPlace
import kotlin.io.encoding.Base64

fun decryptConfig(payload: String, key: String): String = payload.decodeReversed()
    .xorInPlace(key.decodeReversed())
    .xorInPlace(ByteArray(256) { (it * 31).toByte() })
    .decodeToString()

private fun String.decodeReversed() = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(reversed())
