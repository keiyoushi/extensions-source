package keiyoushi.network

import eu.kanade.tachiyomi.AppInfo
import eu.kanade.tachiyomi.extension.BuildConfig
import keiyoushi.utils.applicationContext
import okhttp3.Headers
import java.text.Normalizer

// In its own file: R8 keeps a file's lazy and Regex properties in every extension that uses anything from that file

/**
 * Sets `User-Agent` to one naming the app, the extension and this repository, for sites that ask to tell app traffic
 * apart: `Mihon/0.21.3 Manga_Boomers/1.6.4 Keiyoushi (https://github.com/keiyoushi/extensions-source)`.
 */
fun Headers.Builder.setAppUserAgent(): Headers.Builder = set("User-Agent", appUserAgent)

private val appUserAgent by lazy {
    "$appName/${AppInfo.getVersionName()} ${BuildConfig.EXTENSION_NAME.toProductName()}/${BuildConfig.VERSION_NAME} " +
        "${BuildConfig.REPO_NAME} (${BuildConfig.REPO_URL})"
}

private val appName: String
    get() = with(applicationContext) {
        val label = runCatching { packageManager.getApplicationLabel(applicationInfo).toString().toAppName() }.getOrNull()
        // Suwayomi has neither a label nor a package name
        label?.ifEmpty { null } ?: packageName ?: "Suwayomi"
    }

// Without the build type some apps add to their name
internal fun String.toAppName() = replace(BUILD_TYPE_REGEX, "").toProductName()

// Header values must be ASCII, and a product name has no spaces
internal fun String.toProductName() = Normalizer.normalize(this, Normalizer.Form.NFD)
    .replace(NOT_PRODUCT_NAME_REGEX, "")
    .trim()
    .replace(SPACES_REGEX, "_")

private val BUILD_TYPE_REGEX = Regex(" (?:Nightly|Debug|Dev|Beta|Preview)$")
private val NOT_PRODUCT_NAME_REGEX = Regex("[^A-Za-z0-9._ -]")
private val SPACES_REGEX = Regex(" +")
