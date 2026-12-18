import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yupmanga"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://www.yupmanga.com"
    }
}
