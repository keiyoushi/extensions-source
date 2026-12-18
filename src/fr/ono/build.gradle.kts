import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ono"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "fr"
        baseUrl = "https://www.ono.live"
    }
}
