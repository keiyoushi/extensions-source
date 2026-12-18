import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Guya"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "guya"

    source {
        lang = "en"
        baseUrl = "https://guya.cubari.moe"
    }
}
