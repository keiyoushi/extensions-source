import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Athrea Scans"
    versionCode = 4
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "en"
        baseUrl = "https://athreascans.com"
    }
}
