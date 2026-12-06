import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Aster Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        baseUrl = "https://asterscans.com"
        lang = "en"
    }
}
