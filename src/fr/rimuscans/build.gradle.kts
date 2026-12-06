import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rimu Scans"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://rimu-scans.com"
    }
}
