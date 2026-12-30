import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pepper&Carrot"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "all"
        baseUrl = "https://www.peppercarrot.com"
    }
}
