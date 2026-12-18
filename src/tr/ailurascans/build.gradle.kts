import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ailura Scans"
    theme = "duckscans"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://ailurascans.com"
    }
}
