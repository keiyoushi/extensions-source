import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nicomanga"
    versionCode = 17
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://nicomanga.com"
    }
}
