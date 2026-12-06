import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Menudo-Fansub"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "foolslide"

    source {
        lang = "es"
        baseUrl = "https://www.menudo-fansub.com"
    }
}
