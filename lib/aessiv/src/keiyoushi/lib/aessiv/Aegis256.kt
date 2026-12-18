package keiyoushi.lib.aessiv

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * AEGIS-256 AEAD for IMGX v4 profile p09.
 * Site uses 32-byte tags: (S0^S1^S2)||(S3^S4^S5).
 */
object Aegis256 {
    // Site payloads use the full 256-bit tag: (S0^S1^S2)||(S3^S4^S5).
    private const val TAG_LEN = 32
    private const val STATE_BLOCKS = 6

    private fun init(key: ByteArray, nonce: ByteArray): Array<ByteArray> {
        val k0 = key.copyOfRange(0, 16)
        val k1 = key.copyOfRange(16, 32)
        val n0 = nonce.copyOfRange(0, 16)
        val n1 = nonce.copyOfRange(16, 32)
        val s = Array(STATE_BLOCKS) { ByteArray(16) }
        s[0] = xor16(k0, n0)
        s[1] = xor16(k1, n1)
        s[2] = AEGIS_C1.clone()
        s[3] = AEGIS_C0.clone()
        s[4] = xor16(k0, AEGIS_C0)
        s[5] = xor16(k1, AEGIS_C1)
        val k0n0 = xor16(k0, n0)
        val k1n1 = xor16(k1, n1)
        repeat(4) {
            update(s, k0)
            update(s, k1)
            update(s, k0n0)
            update(s, k1n1)
        }
        return s
    }

    /** S'0 = AESRound(S5, S0 ^ M); S'1 = AESRound(S0, S1); ... S'5 = AESRound(S4, S5) */
    private fun update(s: Array<ByteArray>, m: ByteArray) {
        val s0 = aesRound(s[5], xor16(s[0], m))
        val s1 = aesRound(s[0], s[1])
        val s2 = aesRound(s[1], s[2])
        val s3 = aesRound(s[2], s[3])
        val s4 = aesRound(s[3], s[4])
        val s5 = aesRound(s[4], s[5])
        s[0] = s0
        s[1] = s1
        s[2] = s2
        s[3] = s3
        s[4] = s4
        s[5] = s5
    }

    private fun dec(s: Array<ByteArray>, ci: ByteArray): ByteArray {
        val z = xor16(xor16(xor16(s[1], s[4]), s[5]), and16(s[2], s[3]))
        val xi = xor16(ci, z)
        update(s, xi)
        return xi
    }

    private fun finalize(s: Array<ByteArray>, adLenBits: Long, msgLenBits: Long): ByteArray {
        val lenBuf = ByteArray(16)
        ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(0, adLenBits)
            putLong(8, msgLenBits)
        }
        val t = xor16(s[3], lenBuf)
        repeat(7) { update(s, t) }
        // 256-bit tag: (S0^S1^S2) || (S3^S4^S5)
        val t0 = ByteArray(16)
        val t1 = ByteArray(16)
        for (i in 0 until 3) for (j in 0 until 16) t0[j] = (t0[j].toInt() xor s[i][j].toInt()).toByte()
        for (i in 3 until 6) for (j in 0 until 16) t1[j] = (t1[j].toInt() xor s[i][j].toInt()).toByte()
        return t0 + t1
    }

    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == 32) { "AEGIS-256 key must be 32 bytes" }
        require(nonce.size == 32) { "AEGIS-256 nonce must be 32 bytes" }
        require(ciphertext.size >= TAG_LEN) { "AEGIS-256 ciphertext too short" }

        val s = init(key, nonce)
        // Absorb AD
        var off = 0
        while (off < aad.size) {
            val block = ByteArray(16)
            aad.copyInto(block, 0, off, minOf(off + 16, aad.size))
            update(s, block)
            off += 16
        }

        val msgLen = ciphertext.size - TAG_LEN
        val msg = ByteArray(msgLen)
        // Decrypt full blocks
        var i = 0
        while (i + 16 <= msgLen) {
            val xi = dec(s, ciphertext.copyOfRange(i, i + 16))
            xi.copyInto(msg, i)
            i += 16
        }
        // Partial last block
        val rem = msgLen % 16
        if (rem > 0) {
            val o = msgLen - rem
            val z = xor16(xor16(xor16(s[1], s[4]), s[5]), and16(s[2], s[3]))
            val padded = ByteArray(16)
            ciphertext.copyInto(padded, 0, o, msgLen)
            val out = xor16(padded, z)
            out.copyInto(msg, o, 0, rem)
            val v = ByteArray(16)
            msg.copyInto(v, 0, o, msgLen)
            update(s, v)
        }

        // Verify 256-bit tag
        val expected = finalize(s, aad.size * 8L, msgLen * 8L)
        val provided = ciphertext.copyOfRange(msgLen, msgLen + TAG_LEN)
        var diff = 0
        for (j in 0 until TAG_LEN) diff = diff or (expected[j].toInt() xor provided[j].toInt())
        require(diff == 0) { "AEGIS-256 authentication failed" }
        return msg
    }
}
