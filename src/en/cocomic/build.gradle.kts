import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Cocomic"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://cocomic.co"
    }
}
