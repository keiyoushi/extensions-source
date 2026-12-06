package eu.kanade.tachiyomi.extension.en.asurascans

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AsuraScansDtoTest {

    private val json = Json { ignoreUnknownKeys = true }

    // Shape returned by the API for a locked chapter without a valid premium
    // token: the chapter object has no "pages" field at all.
    @Test
    fun lockedPremiumResponseHasNoPages() {
        val response = """{"data":{"access_gate":"","is_locked":true,"chapter":{"id":271453,"series_id":2207,"number":56,"slug":"chapter-56","page_count":0,"is_premium":true,"early_access_until":"2026-12-06T09:47:25.55109Z","published_at":"2026-12-06T03:47:25.55109Z","series_slug":"sichuans-supreme-king"}}}"""

        val pages = json.decodeFromString<PremiumPageListDto>(response).data.chapter.pages

        assertTrue(pages.isEmpty())
    }

    @Test
    fun unlockedPremiumResponseParsesPages() {
        val response = """{"data":{"access_gate":"","is_locked":false,"chapter":{"id":271448,"number":116,"pages":[{"url":"https://cdn.example.com/116/a.webp","width":900,"height":16000},{"url":"https://cdn.example.com/116/b.webp","tiles":[3,2,1,0],"tile_cols":2,"tile_rows":2}]}}}"""

        val pages = json.decodeFromString<PremiumPageListDto>(response).data.chapter.pages

        assertEquals(2, pages.size)
        assertEquals("https://cdn.example.com/116/a.webp", pages[0].url)
        assertEquals(listOf(3, 2, 1, 0), pages[1].tiles)
        assertEquals(2, pages[1].tileCols)
        assertEquals(2, pages[1].tileRows)
    }

    @Test
    fun refreshResponseParsesTokens() {
        val response = """{"data":{"access_token":"new-access","refresh_token":"new-refresh","user":{"id":1}}}"""

        val data = json.decodeFromString<RefreshTokenDto>(response).data

        assertEquals("new-access", data.accessToken)
        assertEquals("new-refresh", data.refreshToken)
    }

    @Test
    fun refreshResponseWithoutRotatedRefreshToken() {
        val response = """{"data":{"access_token":"new-access"}}"""

        val data = json.decodeFromString<RefreshTokenDto>(response).data

        assertEquals("new-access", data.accessToken)
        assertEquals(null, data.refreshToken)
    }

    @Test
    fun refreshRequestSerializesRefreshToken() {
        assertEquals("""{"refresh_token":"tok"}""", json.encodeToString(RefreshRequestDto("tok")))
    }
}
