import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Tales"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://www.mangatales.com"
    }
}
