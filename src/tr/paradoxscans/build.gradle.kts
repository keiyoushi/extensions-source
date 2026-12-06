import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Paradox Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "initmanga"

    source {
        lang = "tr"
        baseUrl = "https://paradoxscans.com"
    }
}
