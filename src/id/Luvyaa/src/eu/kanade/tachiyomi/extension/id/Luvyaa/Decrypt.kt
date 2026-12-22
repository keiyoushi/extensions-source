@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import android.util.Base64
import keiyoushi.utils.xorInPlace

fun decryptConfig(payload: String, key: String): String = payload.decodeReversed()
    .xorInPlace(key.decodeReversed())
    .xorInPlace(ByteArray(256) { (it * 31).toByte() })
    .decodeToString()

private fun String.decodeReversed() = Base64.decode(reversed(), Base64.DEFAULT)
