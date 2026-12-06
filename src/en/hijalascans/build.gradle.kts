import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hijala Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "iken"

    source {
        baseUrl = "https://en-hijala.com"
        lang = "en"
    }
}
