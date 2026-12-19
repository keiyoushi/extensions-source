package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    @Test
    fun matchesTheObservedSystemEngineInsteadOfTheAppsNewerDefault() {
        assertEquals("Chrome/126.0.0.0 Mobile Safari/537.36", chromiumUserAgent("Chrome/149.0.0.0 Mobile Safari/537.36", "126.0.6423.0"))
    }

    @Test
    fun keepsTheWebViewIdentityIndependentFromTheHttpTransport() {
        assertEquals("Chrome/110.0.0.0 Mobile Safari/537.36", chromiumUserAgent("Chrome/126.0.0.0 Mobile Safari/537.36", "110.0.5481.154"))
    }
}
