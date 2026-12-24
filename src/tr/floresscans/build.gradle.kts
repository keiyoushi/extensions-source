import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Flores Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "golgebahcesi"

    source {
        lang = "tr"
        baseUrl = "https://floresscans.com"
    }
}
