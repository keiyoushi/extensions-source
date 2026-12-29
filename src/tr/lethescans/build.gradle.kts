import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lethe Scans"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "tr"
        baseUrl = "https://www.lethescans.com"
    }
}
