package eu.kanade.tachiyomi.multisrc.catharsis

import keiyoushi.utils.hmacSha256
import keiyoushi.utils.sha256

// Proofs of the site's readers, derived like their own clients do: key = sha256("secret:p"),
// and the header names, build id and live path are cut from the secret.
// The prefix tells the readers apart, e.g. "ax" for Aedex's chapter page, "bv" for its image host, "cw" for Catharsis World.
class ReaderSigner(prefix: String, val secret: String) {
    constructor(prefix: String, t: String, s: String) : this(prefix, "$t:$s".sha256().toHexString())

    private val key = "$secret:p".sha256()

    private val proofName = "$prefix-sig-${secret.substring(7, 15)}"
    val liveName = "$prefix-live-${secret.substring(15, 23)}"
    val buildName = "$prefix-build-${secret.substring(23, 31)}"
    val buildId = secret.substring(31, 43)
    val livePath = secret.substring(43, 51)

    // Proof over "scope.subject.time", e.g. ("c", "slug/chapter") for a chapter and ("p", handle) for a page
    fun proof(scope: String, subject: String, time: Long): Pair<String, String> {
        val signature = "$scope.$subject.$time".hmacSha256(key).toHexString().take(SIGNATURE_LENGTH)
        return proofName to "$time.$signature"
    }

    private companion object {
        const val SIGNATURE_LENGTH = 40
    }
}
