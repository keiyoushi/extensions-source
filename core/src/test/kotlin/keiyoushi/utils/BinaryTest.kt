package keiyoushi.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BinaryTest {

    private val value = 0x8182838485868788uL.toLong()
    private val bigEndian = "00" + "8182838485868788"
    private val littleEndian = "00" + "8887868584838281"

    @Test
    fun readLong() {
        assertEquals(value, bigEndian.decodeHex().readLongBigEndian(1))
        assertEquals(value, littleEndian.decodeHex().readLongLittleEndian(1))
    }

    @Test
    fun writeLong() {
        assertArrayEquals(bigEndian.decodeHex(), ByteArray(9).apply { writeLongBigEndian(1, value) })
        assertArrayEquals(littleEndian.decodeHex(), ByteArray(9).apply { writeLongLittleEndian(1, value) })
    }
}
