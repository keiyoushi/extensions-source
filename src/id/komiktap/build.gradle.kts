import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komiktap"
    versionCode = 5
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl = "https://komiktap.info"
    }
}
