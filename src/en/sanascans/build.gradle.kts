import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sana Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "iken"

    source {
        baseUrl = "https://sanascans.com"
        lang = "en"
    }
}
