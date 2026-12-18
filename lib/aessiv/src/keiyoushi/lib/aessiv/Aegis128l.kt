package keiyoushi.lib.aessiv

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * AEGIS-128L AEAD for IMGX v4 profile p10.
 * Verified against IETF draft-irtf-cfrg-aegis-aead.
 * State: 8 x 128-bit blocks. Key: 16 bytes. Nonce: 16 bytes. Tag: 32 bytes.
 * Processes 256-bit (32-byte) input blocks.
 */
object Aegis128l {
    private const val TAG_LEN = 32

    private fun init(key: ByteArray, nonce: ByteArray): Array<ByteArray> {
        val s = Array(8) { ByteArray(16) }
        val kn = xor16(key, nonce)
        s[0] = kn
        s[1] = AEGIS_C1.clone()
        s[2] = AEGIS_C0.clone()
        s[3] = AEGIS_C1.clone()
        s[4] = kn.clone()
        s[5] = xor16(key, AEGIS_C0)
        s[6] = xor16(key, AEGIS_C1)
        s[7] = xor16(key, AEGIS_C0)
        repeat(10) { update(s, nonce, key) }
        return s
    }

    /** Update(M0, M1): S'0=AESRound(S7,S0^M0), S'1=AESRound(S0,S1), ..., S'4=AESRound(S3,S4^M1), ... */
    private fun update(s: Array<ByteArray>, m0: ByteArray, m1: ByteArray) {
        val sp = Array(8) { ByteArray(16) }
        sp[0] = aesRound(s[7], xor16(s[0], m0))
        sp[1] = aesRound(s[0], s[1])
        sp[2] = aesRound(s[1], s[2])
        sp[3] = aesRound(s[2], s[3])
        sp[4] = aesRound(s[3], xor16(s[4], m1))
        sp[5] = aesRound(s[4], s[5])
        sp[6] = aesRound(s[5], s[6])
        sp[7] = aesRound(s[6], s[7])
        for (i in 0 until 8) s[i] = sp[i]
    }

    /** Dec(ci) for 32-byte block: z0=S1^S6^(S2&S3), z1=S2^S5^(S6&S7) */
    private fun dec(s: Array<ByteArray>, ci: ByteArray): ByteArray {
        val z0 = xor16(xor16(s[1], s[6]), and16(s[2], s[3]))
        val z1 = xor16(xor16(s[2], s[5]), and16(s[6], s[7]))
        val t0 = ci.copyOfRange(0, 16)
        val t1 = ci.copyOfRange(16, 32)
        val out0 = xor16(t0, z0)
        val out1 = xor16(t1, z1)
        update(s, out0, out1)
        return out0 + out1
    }

    private fun finalize(s: Array<ByteArray>, adLenBits: Long, msgLenBits: Long): ByteArray {
        val lb = ByteArray(16)
        ByteBuffer.wrap(lb).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(0, adLenBits)
            putLong(8, msgLenBits)
        }
        val t = xor16(s[2], lb)
        repeat(7) { update(s, t, t) }
        val t0 = ByteArray(16)
        val t1 = ByteArray(16)
        for (i in 0 until 4) {
            for (j in 0 until 16) {
                t0[j] = (t0[j].toInt() xor s[i][j].toInt()).toByte()
                t1[j] = (t1[j].toInt() xor s[i + 4][j].toInt()).toByte()
            }
        }
        return t0 + t1
    }

    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == 16) { "AEGIS-128L key must be 16 bytes" }
        require(nonce.size == 16) { "AEGIS-128L nonce must be 16 bytes" }
        require(ciphertext.size >= TAG_LEN) { "AEGIS-128L ciphertext too short" }

        val s = init(key, nonce)
        // Absorb AD in 32-byte blocks
        var off = 0
        while (off < aad.size) {
            val b0 = ByteArray(16)
            val b1 = ByteArray(16)
            aad.copyInto(b0, 0, off, minOf(off + 16, aad.size))
            if (off + 16 < aad.size) aad.copyInto(b1, 0, off + 16, minOf(off + 32, aad.size))
            update(s, b0, b1)
            off += 32
        }

        val msgLen = ciphertext.size - TAG_LEN
        val msg = ByteArray(msgLen)
        var i = 0
        while (i + 32 <= msgLen) {
            val xi = dec(s, ciphertext.copyOfRange(i, i + 32))
            xi.copyInto(msg, i)
            i += 32
        }
        val rem = msgLen % 32
        if (rem > 0) {
            val o = msgLen - rem
            val z0 = xor16(xor16(s[1], s[6]), and16(s[2], s[3]))
            val z1 = xor16(xor16(s[2], s[5]), and16(s[6], s[7]))
            val padded = ByteArray(32)
            ciphertext.copyInto(padded, 0, o, msgLen)
            val out0 = xor16(padded.copyOfRange(0, 16), z0)
            val out1 = xor16(padded.copyOfRange(16, 32), z1)
            val combined = out0 + out1
            combined.copyInto(msg, o, 0, rem)
            val v = ByteArray(32)
            msg.copyInto(v, 0, o, msgLen)
            update(s, v.copyOfRange(0, 16), v.copyOfRange(16, 32))
        }

        val expected = finalize(s, aad.size * 8L, msgLen * 8L)
        val provided = ciphertext.copyOfRange(msgLen, msgLen + TAG_LEN)
        var diff = 0
        for (j in 0 until TAG_LEN) diff = diff or (expected[j].toInt() xor provided[j].toInt())
        require(diff == 0) { "AEGIS-128L authentication failed" }
        return msg
    }
}
