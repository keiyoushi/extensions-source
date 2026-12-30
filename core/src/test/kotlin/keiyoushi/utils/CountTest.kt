package keiyoushi.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class CountTest {
    @Test
    fun `counts with separators and suffixes`() {
        assertEquals(12_700_538L, "12,700,538".parseCount())
        assertEquals(119_111L, "119.111".parseCount())
        assertEquals(2_700L, "2.7K".parseCount())
        assertEquals(3_800L, "3,8k".parseCount())
        assertEquals(1_700_000L, " 1.7M ".parseCount())
        assertEquals(2_700L, "2.7K views".parseCount())
        assertEquals(1_234L, "1,234 bookmarks".parseCount())
        assertEquals(null, "views".parseCount())
    }
}
