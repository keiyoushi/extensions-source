import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Raven Scans"
    versionCode = 5
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "en"
        baseUrl = "https://ravenscans.org"
    }
}
