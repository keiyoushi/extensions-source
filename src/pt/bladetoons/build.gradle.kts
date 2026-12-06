import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bladetoons"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangotheme"

    source {
        lang = "pt-BR"
        baseUrl = "https://bladetoons.com"
    }
}
