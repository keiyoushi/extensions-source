package keiyoushi.source.model

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class SMangaUpdateTest {

    @Test
    fun detailsAreMarkedInitialized() = runBlocking {
        assertTrue(SMangaUpdate({ SManga("1", "One") }, { emptyList() }).manga().initialized)
        assertTrue(SMangaUpdate(SManga("1", "One"), emptyList()).manga().initialized)
    }
}
