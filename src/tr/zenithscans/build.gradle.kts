import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Zenith Scans"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://zenithscans.com"
        lang = "tr"
    }
}
