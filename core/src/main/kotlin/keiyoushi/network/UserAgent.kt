package keiyoushi.network

import android.webkit.WebView
import okhttp3.Headers

/**
 * Sets `User-Agent` to the one the same browser, at the same version, sends on a phone: Chrome (and other Chromium
 * browsers) and Firefox as on Android, Safari and WKWebView as on an iPhone. Only the platform and mobile tokens change.
 *
 * Left as it is when it already is a phone's. A tablet's (Android without `Mobile`, Firefox's `Tablet`, an iPad) is not
 * a phone's. Any other `User-Agent` becomes Chrome's on a phone, at the installed WebView's version, or is left as it is
 * when no WebView is installed.
 *
 * @throws NullPointerException if the builder has no `User-Agent`.
 */
fun Headers.Builder.setMobileUserAgent(): Headers.Builder = set("User-Agent", get("User-Agent")!!.toMobileUserAgent { webViewChromeVersion })

/**
 * Sets `User-Agent` to the one the same browser, at the same version, sends on a desktop: Chrome (and other Chromium
 * browsers) and Firefox as on Windows, Safari and WKWebView as on a Mac. Only the platform and mobile tokens change;
 * an Android WebView's becomes Chrome's.
 *
 * Left as it is when it already is a desktop's (Windows, macOS, Linux, ChromeOS). Any other `User-Agent` becomes
 * Chrome's on Windows, at the installed WebView's version, or is left as it is when no WebView is installed.
 *
 * @throws NullPointerException if the builder has no `User-Agent`.
 */
fun Headers.Builder.setDesktopUserAgent(): Headers.Builder = set("User-Agent", get("User-Agent")!!.toDesktopUserAgent { webViewChromeVersion })

internal fun String.toMobileUserAgent(chromeVersion: () -> String?): String = browser()?.let {
    when (it) {
        Browser.Chrome -> chromeOnPhone()
        Browser.Firefox -> firefoxOnPhone()
        Browser.WebKit -> safariOnIphone()
    }
} ?: chromeVersion()?.let { windowsChrome(it).chromeOnPhone() } ?: this

internal fun String.toDesktopUserAgent(chromeVersion: () -> String?): String = browser()?.let {
    when (it) {
        Browser.Chrome -> chromeOnWindows()
        Browser.Firefox -> firefoxOnWindows()
        Browser.WebKit -> safariOnMac()
    }
} ?: chromeVersion()?.let(::windowsChrome) ?: this

// The browser, when there is a platform to change
private fun String.browser() = Browser.of(this)?.takeIf { PLATFORM_REGEX in this }

private fun windowsChrome(version: String) = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Safari/537.36"

// Major version of the installed WebView
private val webViewChromeVersion by lazy { WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.') }

private fun String.chromeOnPhone(): String = when {
    // What core sends as Sec-CH-UA-Mobile ?1 and Sec-CH-UA-Platform "Android"
    platform(this) == "Android" && "Mobile" in this -> this
    platform(this) == "Android" -> withMobileSafari()
    else -> withPlatform("(Linux; Android 10; K)").withMobileSafari().replace(" Edg/", " EdgA/")
}

private fun String.chromeOnWindows(): String = if (platform(this) != "Android" && "Mobile" !in this) {
    this
} else {
    withPlatform("(Windows NT 10.0; Win64; x64)")
        .replace(" Mobile Safari/", " Safari/")
        .replace(WEBVIEW_VERSION_REGEX, "")
        .replace(" EdgA/", " Edg/")
}

private fun String.firefoxOnPhone(): String? {
    val platform = platformToken()
    if (platform.startsWith("(Android") && "Mobile" in platform) return this
    val rv = firefoxRv() ?: return null
    return withPlatform("(Android 10; Mobile; rv:$rv)").replace(GECKO_REGEX, "Gecko/$rv")
}

private fun String.firefoxOnWindows(): String? {
    if ("Android" !in platformToken()) return this
    val rv = firefoxRv() ?: return null
    return withPlatform("(Windows NT 10.0; Win64; x64; rv:$rv)").replace(GECKO_REGEX, "Gecko/20100101")
}

private fun String.safariOnIphone(): String {
    if ("iPhone" in platformToken()) return this
    val iphone = withPlatform("(iPhone; CPU iPhone OS ${iosVersion()} like Mac OS X)")
    return when {
        " Mobile/" in iphone -> iphone
        SAFARI_REGEX.containsMatchIn(iphone) -> iphone.replace(SAFARI_REGEX, " Mobile/15E148 Safari/604.1")
        else -> "$iphone Mobile/15E148"
    }
}

private fun String.safariOnMac(): String = if ("Macintosh" in platformToken()) {
    this
} else {
    withPlatform("(Macintosh; Intel Mac OS X 10_15_7)")
        .replace(MOBILE_BUILD_REGEX, "")
        .replace(SAFARI_REGEX, " Safari/605.1.15")
}

private fun String.platformToken() = PLATFORM_REGEX.find(this)?.value.orEmpty()

private fun String.withPlatform(platform: String) = replaceFirst(PLATFORM_REGEX, platform)

private fun String.withMobileSafari() = replaceFirst(" Safari/", " Mobile Safari/")

private fun String.firefoxRv() = FIREFOX_RV_REGEX.find(this)?.groupValues?.get(1)

// An iPad's own version; Safari froze it at 18_6 from Version/26
private fun String.iosVersion(): String {
    IOS_VERSION_REGEX.find(platformToken())?.let { return it.groupValues[1] }
    val (major, minor) = SAFARI_VERSION_REGEX.find(this)?.destructured ?: return "18_6"
    return if (major.toInt() < 26) "${major}_$minor" else "18_6"
}

private val PLATFORM_REGEX = Regex("""\([^)]*\)""")
private val FIREFOX_RV_REGEX = Regex("""rv:([^;)]+)""")
private val GECKO_REGEX = Regex("""Gecko/[^\s]+""")
private val WEBVIEW_VERSION_REGEX = Regex("""Version/[\d.]+ (?=Chrome/)""")
private val SAFARI_REGEX = Regex(""" Safari/[\d.]+$""")
private val MOBILE_BUILD_REGEX = Regex(""" Mobile/\w+""")
private val IOS_VERSION_REGEX = Regex("""OS (\d+(?:_\d+)*) like""")
private val SAFARI_VERSION_REGEX = Regex("""Version/(\d+)\.(\d+)""")
