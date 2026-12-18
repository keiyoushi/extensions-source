import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Vegitoons"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "greenshit"

    source {
        lang = "pt-BR"
        baseUrl = "https://vegitoons.black"
    }
}
