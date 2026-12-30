import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Novatoon"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        baseUrl = "https://novatoon.com"
        lang = "en"
    }
}
