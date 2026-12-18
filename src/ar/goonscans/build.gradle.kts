import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Goon Scans"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "ar"
        baseUrl = "https://goonscans.org"
    }
}
