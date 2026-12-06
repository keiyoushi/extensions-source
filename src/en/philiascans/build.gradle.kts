import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Philia Scans"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://philiascans.org"
        versionId = 5
    }
}
