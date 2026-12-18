import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lava Scans"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "ar"
        baseUrl = "https://lavascans.com"
        id = 3209001028102012989L
    }
}
