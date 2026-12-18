package eu.kanade.tachiyomi.extension.es.aedex

import keiyoushi.utils.sha256

// The site's Cap proof-of-work: for each challenge, the first nonce whose sha256 starts with the target
internal fun solveCap(token: String, challenge: CapChallenge): List<Int> = (1..challenge.count).map { i ->
    val salt = capPrng("$token$i", challenge.saltSize)
    val target = capPrng("$token${i}d", challenge.difficulty)
    generateSequence(0) { it + 1 }.first { "$salt$it".sha256().toHexString().startsWith(target) }
}

// FNV-1a seeded xorshift32, as hex
private fun capPrng(seed: String, length: Int): String {
    var state = seed.fold(FNV_OFFSET_BASIS) { hash, char -> (hash xor char.code) * FNV_PRIME }
    return buildString {
        while (this.length < length) {
            state = state xor (state shl 13)
            state = state xor (state ushr 17)
            state = state xor (state shl 5)
            append(state.toUInt().toString(16).padStart(8, '0'))
        }
    }.take(length)
}

private const val FNV_OFFSET_BASIS = 0x811c9dc5.toInt()
private const val FNV_PRIME = 0x01000193
