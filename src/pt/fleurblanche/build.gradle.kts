import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Fleur Blanche"
    versionCode = 7
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://squadxfbs.com"
    }
}
