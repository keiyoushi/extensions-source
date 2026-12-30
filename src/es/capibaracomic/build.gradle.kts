import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Capibara Comic"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "es"
        baseUrl = "https://capibaracomic.com"
    }
}
