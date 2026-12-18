import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Orion Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "iken"

    source {
        baseUrl = "https://orion-scans.com"
        lang = "en"
    }
}
