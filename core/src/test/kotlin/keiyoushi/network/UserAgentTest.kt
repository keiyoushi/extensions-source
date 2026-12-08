package keiyoushi.network

import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    private val chromePhone = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Mobile Safari/537.36"
    private val chromeTablet = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36"
    private val chromeWindows = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36"
    private val chromeMac = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36"
    private val webView = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP2A.240805.005; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/155.0.7451.12 Mobile Safari/537.36"
    private val edgePhone = "$chromePhone EdgA/155.0.0.0"
    private val edgeWindows = "$chromeWindows Edg/155.0.0.0"
    private val firefoxPhone = "Mozilla/5.0 (Android 10; Mobile; rv:158.0) Gecko/158.0 Firefox/158.0"
    private val firefoxTablet = "Mozilla/5.0 (Android 14; Tablet; rv:158.0) Gecko/158.0 Firefox/158.0"
    private val firefoxWindows = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:158.0) Gecko/20100101 Firefox/158.0"
    private val firefoxLinux = "Mozilla/5.0 (X11; Linux x86_64; rv:158.0) Gecko/20100101 Firefox/158.0"
    private val safariIphone = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Mobile/15E148 Safari/604.1"
    private val safariMac = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    private val safariIpad = "Mozilla/5.0 (iPad; CPU OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Mobile/15E148 Safari/604.1"
    private val wkWebViewIphone = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
    private val wkWebViewMac = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko)"

    @Test
    fun chromeToMobile() {
        assertEquals(chromePhone, chromeWindows.toMobileUserAgent())
        assertEquals(chromePhone, chromeMac.toMobileUserAgent())
        assertEquals(chromePhone, chromeTablet.toMobileUserAgent())
        assertEquals(edgePhone, edgeWindows.toMobileUserAgent())
    }

    @Test
    fun chromeToDesktop() {
        assertEquals(chromeWindows, chromePhone.toDesktopUserAgent())
        assertEquals(chromeWindows, chromeTablet.toDesktopUserAgent())
        assertEquals(edgeWindows, edgePhone.toDesktopUserAgent())
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.7451.12 Safari/537.36",
            webView.toDesktopUserAgent(),
        )
    }

    @Test
    fun firefoxToMobile() {
        assertEquals(firefoxPhone, firefoxWindows.toMobileUserAgent())
        assertEquals(firefoxPhone, firefoxLinux.toMobileUserAgent())
        assertEquals(firefoxPhone, firefoxTablet.toMobileUserAgent())
    }

    @Test
    fun firefoxToDesktop() {
        assertEquals(firefoxWindows, firefoxPhone.toDesktopUserAgent())
        assertEquals(firefoxWindows, firefoxTablet.toDesktopUserAgent())
    }

    @Test
    fun webKitToMobile() {
        assertEquals(safariIphone, safariMac.toMobileUserAgent())
        assertEquals(safariIphone, safariIpad.toMobileUserAgent())
        assertEquals(wkWebViewIphone, wkWebViewMac.toMobileUserAgent())
        assertEquals(
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1",
            safariMac.replace("Version/26.0", "Version/17.5").toMobileUserAgent(),
        )
    }

    @Test
    fun webKitToDesktop() {
        assertEquals(safariMac, safariIphone.toDesktopUserAgent())
        assertEquals(safariMac, safariIpad.toDesktopUserAgent())
        assertEquals(wkWebViewMac, wkWebViewIphone.toDesktopUserAgent())
    }

    @Test
    fun targetFormUnchanged() {
        for (ua in listOf(chromePhone, webView, edgePhone, firefoxPhone, safariIphone, wkWebViewIphone)) {
            assertEquals(ua, ua.toMobileUserAgent())
        }
        for (ua in listOf(chromeWindows, chromeMac, edgeWindows, firefoxWindows, firefoxLinux, safariMac, wkWebViewMac)) {
            assertEquals(ua, ua.toDesktopUserAgent())
        }
    }

    @Test
    fun unrecognisedUnchanged() {
        for (ua in listOf("okhttp/5.3.2", "MangaApp/2.1 (Android 14)", "", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Firefox/120.0", "Mozilla/5.0 (Android 14; Mobile) Firefox/120.0")) {
            assertEquals(ua, ua.toMobileUserAgent())
            assertEquals(ua, ua.toDesktopUserAgent())
        }
    }

    @Test
    fun clientHintsMatchTheTarget() {
        for (ua in listOf(chromeWindows, chromeTablet, webView, edgeWindows)) {
            val mobile = Browser.Chrome.clientHints(ua.toMobileUserAgent())
            assertEquals("?1", mobile["Sec-CH-UA-Mobile"])
            assertEquals("\"Android\"", mobile["Sec-CH-UA-Platform"])
            val desktop = Browser.Chrome.clientHints(ua.toDesktopUserAgent())
            assertEquals("?0", desktop["Sec-CH-UA-Mobile"])
            assertEquals("\"Windows\"", desktop["Sec-CH-UA-Platform"])
        }
    }

    @Test
    fun setsTheBuilderUserAgent() {
        assertEquals(chromePhone, Headers.Builder().add("User-Agent", chromeWindows).setMobileUserAgent()["User-Agent"])
        assertEquals(chromeWindows, Headers.Builder().add("User-Agent", chromePhone).setDesktopUserAgent()["User-Agent"])
    }
}
