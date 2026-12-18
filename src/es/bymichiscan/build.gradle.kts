import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bymichi Scan"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "es"
        baseUrl = "https://bymichiby.com"
    }
}
