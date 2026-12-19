package eu.kanade.tachiyomi.extension.ja.pdftoshokan

internal val CHROME_VERSION_REGEX = Regex("""Chrome/([\d.]+)""")

internal fun chromiumUserAgent(template: String, version: String): String = template.replace(CHROME_VERSION_REGEX) {
    "Chrome/${version.substringBefore('.')}.0.0.0"
}
