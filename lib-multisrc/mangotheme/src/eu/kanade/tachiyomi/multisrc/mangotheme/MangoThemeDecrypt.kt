package eu.kanade.tachiyomi.multisrc.mangotheme

import keiyoushi.utils.decodeHex
import keiyoushi.utils.sha256
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object MangoThemeDecrypt {

    private const val SALT = "salt"
    private const val ALGORITHM = "AES"
    private const val TRANSFORMATION = "AES/CBC/PKCS5Padding"

    fun decrypt(payload: String, keyString: String): String {
        val trimmedPayload = payload.trim()

        if (trimmedPayload.startsWith("{") || trimmedPayload.startsWith("[")) {
            return trimmedPayload
        }

        val parts = trimmedPayload.split(":", limit = 2)
        require(parts.size == 2) { "Invalid encrypted payload" }

        val keyBytes = (keyString + SALT).sha256()

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, ALGORITHM),
            IvParameterSpec(parts[0].decodeHex()),
        )

        return cipher.doFinal(parts[1].decodeHex()).decodeToString()
    }
}
